package com.example.data.remote

import com.example.BuildConfig
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object SteamGridDbClient {
    private const val BASE_URL = "https://www.steamgriddb.com/api/v2/"
    private const val PLACEHOLDER_KEY = "MY_STEAMGRIDDB_API_KEY"

    fun configuredApiKey(): String? {
        val raw = runCatching { BuildConfig.STEAMGRIDDB_API_KEY }.getOrNull()?.trim()
        return raw?.takeIf { it.isNotEmpty() && it != PLACEHOLDER_KEY }
    }

    fun isConfigured(): Boolean = configuredApiKey() != null

    val okHttpClient: OkHttpClient by lazy {
        val authInterceptor = Interceptor { chain ->
            val key = configuredApiKey()
            val reqBuilder = chain.request().newBuilder()
                .header("Accept", "application/json")
            if (key != null) {
                reqBuilder.header("Authorization", "Bearer $key")
            }
            chain.proceed(reqBuilder.build())
        }
        OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    val api: SteamGridDbApi by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(SteamGridDbApi::class.java)
    }
}
