package com.linarez.nexusfilm.provider

/**
 * Contrato binario que implementan los JARs de proveedores (Gnula, Cuevana3, JKAnime, LatAnime, etc.)
 * cargados dinámicamente mediante DexClassLoader + ServiceLoader.
 */
interface ContentProvider {
    val name: String
    val baseUrl: String

    suspend fun getHomepage(): Result<List<MediaItem>>

    suspend fun search(query: String): Result<List<MediaItem>>

    suspend fun getDetails(url: String): Result<MediaDetails>

    suspend fun getSources(url: String): Result<List<VideoSource>>

    suspend fun getContentByCategory(category: String, page: Int = 1): Result<List<MediaItem>>
}
