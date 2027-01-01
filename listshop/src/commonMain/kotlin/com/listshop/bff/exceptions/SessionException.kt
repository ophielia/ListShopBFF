package com.listshop.bff.exceptions

open class SessionException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)

class SessionInitializationException(message: String? = null, cause: Throwable? = null) : SessionException(message, cause)

class SessionInvalidationException(message: String? = null, cause: Throwable? = null) : SessionException(message, cause)

class SessionLoadDataException(message: String? = null, cause: Throwable? = null) : SessionException(message, cause)

