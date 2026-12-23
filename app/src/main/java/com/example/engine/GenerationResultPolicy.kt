package com.example.engine

/**
 * A quality retry is optional. Once one image has completed successfully, a later
 * retry failure must not erase that usable result or turn the whole request into
 * a false generation failure.
 */
internal fun <T> retainLastSuccessfulGeneration(
    currentResult: Result<T>,
    lastSuccessful: T?
): Result<T> = if (currentResult.isFailure && lastSuccessful != null) {
    Result.success(lastSuccessful)
} else {
    currentResult
}
