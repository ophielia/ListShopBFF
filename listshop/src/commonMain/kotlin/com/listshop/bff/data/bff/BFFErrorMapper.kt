package com.listshop.bff.data.bff

import com.listshop.bff.exceptions.ServerErrorException
import kotlin.coroutines.cancellation.CancellationException

internal object BFFErrorMapper {

    fun fromException(exception: Exception): BFFError =
        when (exception) {
            is CancellationException -> throw exception
            is ServerErrorException ->
                BFFError.OperationFailed(FailureReason.ServerFailure)
            else -> BFFError.Unexpected
        }
}
