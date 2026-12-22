package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class SgdbSearchResponse(
    @Json(name = "success") val success: Boolean = false,
    @Json(name = "data") val data: List<SgdbGame> = emptyList()
)

@JsonClass(generateAdapter = true)
data class SgdbGame(
    @Json(name = "id") val id: Int,
    @Json(name = "name") val name: String
)

@JsonClass(generateAdapter = true)
data class SgdbGridsResponse(
    @Json(name = "success") val success: Boolean = false,
    @Json(name = "data") val data: List<SgdbGrid> = emptyList()
)

@JsonClass(generateAdapter = true)
data class SgdbGrid(
    @Json(name = "id") val id: Int,
    @Json(name = "url") val url: String,
    @Json(name = "thumb") val thumb: String? = null,
    @Json(name = "width") val width: Int = 600,
    @Json(name = "height") val height: Int = 900,
    @Json(name = "score") val score: Int = 0
)

interface SteamGridDbApi {
    @GET("search/autocomplete/{term}")
    suspend fun searchGames(
        @Path("term") term: String
    ): SgdbSearchResponse

    @GET("grids/game/{gameId}")
    suspend fun getGridsForGame(
        @Path("gameId") gameId: Int,
        @Query("dimensions") dimensions: String = "600x900",
        @Query("types") types: String = "static",
        @Query("mimes") mimes: String = "image/png,image/jpeg,image/webp",
        @Query("nsfw") nsfw: String = "false",
        @Query("humor") humor: String = "false"
    ): SgdbGridsResponse
}
