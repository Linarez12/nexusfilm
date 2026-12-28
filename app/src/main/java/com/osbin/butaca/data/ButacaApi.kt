package com.osbin.butaca.data

import com.osbin.butaca.BuildConfig
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface ButacaApi {
    @GET("config")
    suspend fun config(): SiteConfig

    @GET("home")
    suspend fun home(): HomeResponse

    @GET("items")
    suspend fun items(
        @Query("type") type: String = "",
        @Query("genre") genre: String = "",
        @Query("orderby") orderby: String = "latest",
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 24,
    ): PagedResponse

    @GET("item/{id}")
    suspend fun item(@Path("id") id: Int): ItemDetail

    @GET("search")
    suspend fun search(@Query("q") q: String, @Query("page") page: Int = 1): PagedResponse

    @GET("exists")
    suspend fun exists(@Query("ids") ids: String): ExistsResponse

    @GET("genres")
    suspend fun genres(): List<Genre>

    @POST("request")
    suspend fun submitRequest(@Body body: MovieRequestPayload): FeedbackApiResponse

    @POST("report")
    suspend fun submitReport(@Body body: ReportPayload): FeedbackApiResponse

    companion object {
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
            explicitNulls = false
        }

        fun create(context: android.content.Context): ButacaApi {
            val base = BuildConfig.SITE_URL.trimEnd('/') + "/wp-json/butaca/v1/"
            val client = Net.client(context).newBuilder()
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("Accept", "application/json")
                        // Siempre pedir datos frescos: si borras algo en WordPress, la app lo nota al instante
                        .header("Cache-Control", "no-cache").build())
                }
                .build()
            return Retrofit.Builder()
                .baseUrl(base)
                .client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ButacaApi::class.java)
        }
    }
}
