package com.listshop.bff.data.bff

sealed interface LegacyBFFResult<out T> {
    data class Success<T>(val value: T) : LegacyBFFResult<T>
    data class Failure(val error: LegacyBFFError) : LegacyBFFResult<Nothing>
}
