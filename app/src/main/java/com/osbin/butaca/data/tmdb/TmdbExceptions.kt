package com.osbin.butaca.data.tmdb

sealed class TmdbException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

class TmdbAuthException(val statusCode: Int, message: String) : TmdbException(message)
class TmdbNotFoundException(message: String) : TmdbException(message)
class TmdbRateLimitException(val retryAfterSec: Int? = null, message: String) : TmdbException(message)
class TmdbNetworkException(message: String, cause: Throwable? = null) : TmdbException(message, cause)
class TmdbParseException(message: String, cause: Throwable? = null) : TmdbException(message, cause)
class TmdbHttpException(val statusCode: Int, message: String) : TmdbException(message)
