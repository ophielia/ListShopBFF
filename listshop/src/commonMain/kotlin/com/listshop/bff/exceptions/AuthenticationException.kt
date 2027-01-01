package com.listshop.bff.exceptions

open class AuthenticationException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)

class AuthorizationException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)

class LoginException(message: String? = null, cause: Throwable? = null) : AuthenticationException(message, cause)

class LoginServerException(message: String? = null, cause: Throwable? = null) : AuthenticationException(message, cause)

class LoginBadCredentialsException(message: String? = null, cause: Throwable? = null) : AuthenticationException(message, cause)

class UserDeletionException(message: String? = null, cause: Throwable? = null) : AuthenticationException(message, cause)
class SignUpException(message: String? = null, cause: Throwable? = null) : AuthenticationException(message, cause)

class LogoutException(message: String? = null, cause: Throwable? = null) : AuthenticationException(message, cause)

class NonProvisionedException(message: String? = null, cause: Throwable? = null) :
    AuthenticationException(message, cause)
