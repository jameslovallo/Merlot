package merlot;

import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Downloads the latest Wine / Box64 / DXVK / VKD3D / PRoot runtime packages and packs them into
 * the APK:
 *  - executable payloads (ELF and PE files) become jniLibs named libmw_*.so so Android extracts
 *    them into nativeLibraryDir, where the app is allowed to execute / map them.
 *  - Wine data files (share/wine/...) become assets under runtime/data/.
 *  - runtime/bundle.json records the version of each package and the guest path of each payload.
 */
public abstract class BundleRuntimeTask extends DefaultTask {

    @Input
    public abstract ListProperty<String> getPackageIds();

    @Input
    public abstract ListProperty<String> getPackageTitles();

    @Input
    public abstract ListProperty<String> getPackageUrls();

    @Input
    public abstract ListProperty<String> getPackageFileNames();

    @Internal
    public abstract DirectoryProperty getCacheDir();

    @OutputDirectory
    public abstract DirectoryProperty getOutputDir();

    private static final String SYSTEM32_PLACEHOLDER = "@@SYSTEM32@@/";
    private static final String SYSWOW64_PLACEHOLDER = "@@SYSWOW64@@/";

    @TaskAction
    public void bundle() throws Exception {
        File outRoot = getOutputDir().get().getAsFile();
        File cacheDir = getCacheDir().get().getAsFile();
        File jniDir = new File(outRoot, "jniLibs/arm64-v8a");
        File assetsDir = new File(outRoot, "assets");
        File dataRoot = new File(assetsDir, "runtime/data");
        deleteRecursively(jniDir);
        deleteRecursively(assetsDir);
        mkdirs(jniDir);
        mkdirs(dataRoot);
        mkdirs(cacheDir);

        List<String> ids = getPackageIds().get();
        List<String> titles = getPackageTitles().get();
        List<String> urls = getPackageUrls().get();
        List<String> fileNames = getPackageFileNames().get();

        List<Map<String, Object>> libBindings = new ArrayList<>();
        Set<String> bindingKeys = new LinkedHashSet<>();
        List<String> dataFiles = new ArrayList<>();
        List<Map<String, Object>> components = new ArrayList<>();
        JsonSlurper json = new JsonSlurper();

        for (int index = 0; index < ids.size(); index++) {
            String id = ids.get(index);
            String title = titles.get(index);
            String url = urls.get(index);
            String fileName = fileNames.get(index);

            File archive = download(cacheDir, url, fileName);
            getLogger().lifecycle("Merlot runtime: unpacking {} ({} MB)", fileName, archive.length() / (1024 * 1024));

            String version = "";
            String description = "";

            if ("proot".equals(id)) {
                File out = new File(jniDir, "libmw_proot.so");
                Files.copy(archive.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
                version = "static-aarch64";
                description = "Static PRoot for Android ARM64 (runs the bundled Wine prefix inside Merlot storage)";
            } else {
                List<String[]> packaged = new ArrayList<>(); // archive path -> guest target
                List<String[]> symlinks = new ArrayList<>(); // archive path -> raw link name
                File scratch = new File(cacheDir, "scratch-" + id);
                deleteRecursively(scratch);
                mkdirs(scratch);

                try (InputStream fileIn = new FileInputStream(archive);
                     TarArchiveInputStream tar = openTar(fileIn)) {
                    TarArchiveEntry entry;
                    while ((entry = tar.getNextEntry()) != null) {
                        String path = normalize(entry.getName());
                        if (entry.isDirectory()) continue;
                        if (entry.isSymbolicLink()) {
                            symlinks.add(new String[]{path, entry.getLinkName()});
                            continue;
                        }
                        if ("profile.json".equals(path)) {
                            byte[] all = tar.readAllBytes();
                            try {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> profile = (Map<String, Object>) json.parseText(new String(all, StandardCharsets.UTF_8));
                                if (profile.get("versionName") != null) version = String.valueOf(profile.get("versionName"));
                                if (profile.get("description") != null) description = String.valueOf(profile.get("description"));
                            } catch (Exception ignored) {
                                // Malformed profile: keep going with defaults.
                            }
                            continue;
                        }
                        if ("prefixPack.txz".equals(path) || "prefixPack.tar.xz".equals(path)) {
                            // The Wine prefix is created on-device by wineboot using the bundled DLLs.
                            continue;
                        }
                        if ("wine".equals(id) && path.startsWith("share/")) {
                            File out = new File(dataRoot, "opt/wine/" + path);
                            mkdirs(out.getParentFile());
                            try (OutputStream os = new FileOutputStream(out)) {
                                copyStream(tar, os);
                            }
                            dataFiles.add("runtime/data/opt/wine/" + path);
                            continue;
                        }

                        File tmp = new File(scratch, "entry.bin");
                        byte[] head = copyEntry(tar, tmp);
                        boolean elf = isElf(head);
                        boolean pe = isPe(head);
                        String guestTarget = null;
                        String leaf = leafName(path);

                        if ("wine".equals(id) && (path.startsWith("bin/") || path.startsWith("lib/wine/aarch64-unix/")) && elf) {
                            guestTarget = "/opt/wine/" + path;
                        } else if ("wine".equals(id) && path.startsWith("lib/wine/") && pe) {
                            guestTarget = "/opt/wine/" + path;
                        } else if ("fexcore".equals(id) && path.startsWith("aarch64-unix/") && elf) {
                            guestTarget = "/opt/wine/lib/wine/aarch64-unix/" + leaf;
                        } else if ("fexcore".equals(id) && path.startsWith("system32/") && pe) {
                            guestTarget = SYSTEM32_PLACEHOLDER + leaf;
                        } else if ("wowbox64".equals(id) && path.startsWith("system32/") && pe) {
                            guestTarget = SYSTEM32_PLACEHOLDER + leaf;
                        } else if ("box64".equals(id) && "box64".equals(path) && elf) {
                            guestTarget = "/opt/box64/box64";
                        } else if (("dxvk".equals(id) || "vkd3d".equals(id)) && path.startsWith("system32/") && pe) {
                            guestTarget = SYSTEM32_PLACEHOLDER + leaf;
                        } else if (("dxvk".equals(id) || "vkd3d".equals(id)) && path.startsWith("syswow64/") && pe) {
                            guestTarget = SYSWOW64_PLACEHOLDER + leaf;
                        }

                        if (guestTarget != null) {
                            String libName = registerLib(jniDir, id, path, tmp, guestTarget, libBindings, bindingKeys);
                            packaged.add(new String[]{path, guestTarget, libName});
                        }
                        tmp.delete();
                    }
                }
                deleteRecursively(scratch);

                // Wine bin/* entries are symlinks into lib/wine/aarch64-unix; bind them to the same library.
                if ("wine".equals(id)) {
                    Map<String, String> linkTargets = new LinkedHashMap<>();
                    for (String[] link : symlinks) {
                        linkTargets.put(link[0], link[1]);
                    }
                    for (String linkPath : linkTargets.keySet()) {
                        String guestTarget;
                        if (linkPath.startsWith("bin/") || linkPath.startsWith("lib/wine/")) {
                            guestTarget = "/opt/wine/" + linkPath;
                        } else {
                            continue;
                        }
                        String resolved = resolveLink(linkPath, linkTargets);
                        for (String[] item : packaged) {
                            if (item[0].equals(resolved)) {
                                registerBinding(item[2], guestTarget, libBindings, bindingKeys);
                                break;
                            }
                        }
                    }
                }
            }

            if (version.isEmpty()) version = "latest";
            Map<String, Object> component = new LinkedHashMap<>();
            component.put("id", id);
            component.put("title", title);
            component.put("version", version);
            component.put("description", description);
            component.put("url", url);
            component.put("size", archive.length());
            components.add(component);
        }

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("generatedAt", System.currentTimeMillis());
        manifest.put("components", components);
        manifest.put("libs", libBindings);
        manifest.put("data", dataFiles);
        mkdirs(new File(assetsDir, "runtime"));
        Files.write(
            new File(assetsDir, "runtime/bundle.json").toPath(),
            JsonOutput.prettyPrint(JsonOutput.toJson(manifest)).getBytes(StandardCharsets.UTF_8)
        );
        getLogger().lifecycle(
            "Merlot runtime bundled: {} native payloads, {} data files, {} packages",
            libBindings.size(), dataFiles.size(), components.size()
        );
    }

    private static String registerLib(
        File jniDir,
        String component,
        String path,
        File source,
        String guestTarget,
        List<Map<String, Object>> libBindings,
        Set<String> bindingKeys
    ) throws IOException {
        String libName = "libmw_" + component + "_" + sanitize(path) + ".so";
        File out = new File(jniDir, libName);
        Files.copy(source.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
        registerBinding(libName, guestTarget, libBindings, bindingKeys);
        return libName;
    }

    private static void registerBinding(
        String libName,
        String guestTarget,
        List<Map<String, Object>> libBindings,
        Set<String> bindingKeys
    ) {
        String key = libName + "|" + guestTarget;
        if (bindingKeys.add(key)) {
            Map<String, Object> binding = new LinkedHashMap<>();
            binding.put("lib", libName);
            binding.put("target", guestTarget);
            libBindings.add(binding);
        }
    }

    private static File download(File cacheDir, String url, String fileName) throws IOException {
        File out = new File(cacheDir, fileName);
        if (out.isFile() && out.length() > 0L) return out;
        File tmp = new File(cacheDir, fileName + ".part");
        URL current = new URL(url);
        int redirects = 0;
        while (true) {
            HttpURLConnection conn = (HttpURLConnection) current.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(30_000);
            conn.setReadTimeout(300_000);
            conn.setRequestProperty("User-Agent", "Merlot-Build/1.0");
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null) throw new IOException("Redirect without Location for " + url + " (HTTP " + code + ")");
                current = new URL(current, location);
                if (++redirects > 10) throw new IOException("Too many redirects for " + url);
                continue;
            }
            if (code != 200) {
                conn.disconnect();
                throw new IOException("Download failed for " + url + ": HTTP " + code);
            }
            try (InputStream in = conn.getInputStream(); OutputStream os = new FileOutputStream(tmp)) {
                in.transferTo(os);
            }
            conn.disconnect();
            break;
        }
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) {
            Files.copy(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            tmp.delete();
        }
        return out;
    }

    private static TarArchiveInputStream openTar(InputStream rawIn) throws IOException {
        BufferedInputStream raw = new BufferedInputStream(rawIn, 1 << 16);
        raw.mark(8);
        byte[] magic = new byte[6];
        int n = raw.read(magic);
        raw.reset();
        InputStream stream;
        if (n >= 6 && (magic[0] & 0xFF) == 0xFD && (magic[1] & 0xFF) == 0x37 && (magic[2] & 0xFF) == 0x7A) {
            stream = new XZCompressorInputStream(raw, true);
        } else if (n >= 4 && (magic[0] & 0xFF) == 0x28 && (magic[1] & 0xFF) == 0xB5
            && (magic[2] & 0xFF) == 0x2F && (magic[3] & 0xFF) == 0xFD) {
            stream = new ZstdCompressorInputStream(raw);
        } else if (n >= 2 && (magic[0] & 0xFF) == 0x1F && (magic[1] & 0xFF) == 0x8B) {
            stream = new GzipCompressorInputStream(raw);
        } else {
            stream = raw;
        }
        return new TarArchiveInputStream(stream);
    }

    private static byte[] copyEntry(InputStream src, File dst) throws IOException {
        mkdirs(dst.getParentFile());
        byte[] head = new byte[4];
        int got = 0;
        try (OutputStream out = new FileOutputStream(dst)) {
            while (got < 4) {
                int r = src.read(head, got, 4 - got);
                if (r <= 0) break;
                got += r;
            }
            out.write(head, 0, got);
            copyStream(src, out);
        }
        return head;
    }

    private static void copyStream(InputStream src, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        int r;
        while ((r = src.read(buf)) > 0) {
            out.write(buf, 0, r);
        }
    }

    private static boolean isElf(byte[] head) {
        return head[0] == 0x7F && head[1] == 'E' && head[2] == 'L' && head[3] == 'F';
    }

    private static boolean isPe(byte[] head) {
        return head[0] == 'M' && head[1] == 'Z';
    }

    private static String resolveLink(String linkPath, Map<String, String> linkTargets) {
        String current = linkPath;
        for (int depth = 0; depth < 10; depth++) {
            String rawTarget = linkTargets.get(current);
            if (rawTarget == null) return current;
            Path resolvedPath;
            if (rawTarget.startsWith("/")) {
                resolvedPath = Paths.get(rawTarget);
            } else {
                Path parent = Paths.get(current).getParent();
                resolvedPath = parent == null ? Paths.get(rawTarget) : parent.resolve(rawTarget);
            }
            String resolved = normalize(resolvedPath.normalize().toString().replace('\\', '/'));
            if (!linkTargets.containsKey(resolved)) return resolved;
            current = resolved;
        }
        return current;
    }

    private static String normalize(String path) {
        String p = path;
        while (p.startsWith("./")) p = p.substring(2);
        while (p.startsWith("/")) p = p.substring(1);
        return p;
    }

    private static String leafName(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static String sanitize(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (char ch : value.toLowerCase().toCharArray()) {
            sb.append(Character.isLetterOrDigit(ch) ? ch : '_');
        }
        return sb.toString();
    }

    private static void mkdirs(File dir) {
        if (dir != null && !dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IllegalStateException("Could not create directory " + dir);
        }
    }

    private static void deleteRecursively(File file) throws IOException {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        if (!file.delete() && file.exists()) {
            throw new IOException("Could not delete " + file);
        }
    }
}
