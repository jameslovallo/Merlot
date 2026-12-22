package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class GitHubRelease(
    @Json(name = "tag_name") val tagName: String = "",
    @Json(name = "name") val name: String? = null,
    @Json(name = "html_url") val htmlUrl: String = "",
    @Json(name = "published_at") val publishedAt: String? = null,
    @Json(name = "body") val body: String? = null,
    @Json(name = "assets") val assets: List<GitHubAsset> = emptyList()
)

@JsonClass(generateAdapter = true)
data class GitHubAsset(
    @Json(name = "name") val name: String = "",
    @Json(name = "size") val size: Long = 0L,
    @Json(name = "browser_download_url") val browserDownloadUrl: String = "",
    @Json(name = "content_type") val contentType: String? = null
)

interface GitHubReleasesApi {
    @GET("repos/ptitSeb/box64/releases/latest")
    suspend fun latestBox64(): GitHubRelease

    @GET("repos/Kron4ek/Wine-Builds/releases/latest")
    suspend fun latestWineBuilds(): GitHubRelease

    @GET("repos/brunodev85/winlator/releases/latest")
    suspend fun latestWinlator(): GitHubRelease
}

object GitHubReleasesClient {
    private const val BASE_URL = "https://api.github.com/"

    private val okHttpClient: OkHttpClient by lazy {
        val headerInterceptor = Interceptor { chain ->
            val req = chain.request().newBuilder()
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Merlot-Android/1.0")
                .build()
            chain.proceed(req)
        }
        OkHttpClient.Builder()
            .addInterceptor(headerInterceptor)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    val api: GitHubReleasesApi by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(GitHubReleasesApi::class.java)
    }
}
