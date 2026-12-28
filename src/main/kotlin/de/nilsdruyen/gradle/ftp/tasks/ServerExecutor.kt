package de.nilsdruyen.gradle.ftp.tasks

import de.nilsdruyen.gradle.ftp.ServerTarget
import org.gradle.api.GradleException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

internal fun executeOnTargets(
    targets: List<ServerTarget>,
    parallel: Boolean,
    action: (ServerTarget) -> Unit,
) {
    if (targets.size <= 1 || !parallel) {
        targets.forEach(action)
        return
    }

    val executor = Executors.newFixedThreadPool(targets.size)
    var interrupted = false
    val failures = try {
        val futures = targets.map { target ->
            target.name to executor.submit<Unit> { action(target) }
        }
        collectFailures(futures) { interrupted = true }
    } finally {
        if (interrupted) {
            executor.shutdownNow()
        } else {
            executor.shutdown()
        }
    }

    if (failures.isNotEmpty()) {
        throwCombinedFailure(failures)
    }
}

private fun collectFailures(
    futures: List<Pair<String, Future<Unit>>>,
    onInterrupted: () -> Unit,
): List<Pair<String, Throwable>> {
    val failures = mutableListOf<Pair<String, Throwable>>()
    futures.forEach { (name, future) ->
        try {
            future.get()
        } catch (e: ExecutionException) {
            failures.add(name to (e.cause ?: e))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            onInterrupted()
            failures.add(name to e)
        }
    }
    return failures
}

private fun throwCombinedFailure(failures: List<Pair<String, Throwable>>): Nothing {
    val failedNames = failures.joinToString(", ") { it.first }
    val primary = failures.first().second
    val exception = GradleException(
        "SFTP operation failed for server(s): $failedNames",
        primary,
    )
    failures.drop(1).forEach { (_, cause) ->
        exception.addSuppressed(cause)
    }
    throw exception
}