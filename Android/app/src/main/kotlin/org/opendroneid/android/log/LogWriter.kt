/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.log

import org.opendroneid.android.scan.Sighting
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private val logger = KotlinLogging.logger {}

/**
 * Writes sightings to a CSV file in [CsvLogFormat], on [executor]. Lines are flushed at most
 * once a second, and on [close]. Opening the file is disk work: construct it off the main thread.
 *
 * @param executor runs the writes in order, so it must be single-threaded. This class owns it and
 *   shuts it down on [close].
 * @throws IOException when the file can't be opened.
 */
class LogWriter @Throws(IOException::class) constructor(
    file: File,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "csv-log") },
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val writer: BufferedWriter = file.bufferedWriter(Charsets.UTF_8)
    private var lastFlushMillis = clockMillis()

    init {
        write(CsvLogFormat.header)
    }

    /** Queues one line for [sighting]; [distanceM] is the distance to the drone when known. */
    fun log(sighting: Sighting, distanceM: Float?) = write(CsvLogFormat.row(session, sighting, distanceM))

    /**
     * Closes the file once what is queued has been written, without waiting for it, so it can be
     * called from the main thread. Lines logged afterwards are dropped.
     */
    fun close() {
        if (executor.isShutdown.not()) {
            executor.execute { runCatchingIo("close") { writer.close() } }
            executor.shutdown()
        }
    }

    private fun write(line: String) {
        if (executor.isShutdown.not()) {
            executor.execute {
                runCatchingIo("write") {
                    writer.write(line)
                    writer.newLine()
                    val now = clockMillis()
                    if (now - lastFlushMillis > 1000) {
                        writer.flush()
                        lastFlushMillis = now
                    }
                }
            }
        }
    }

    private inline fun runCatchingIo(action: String, block: () -> Unit) {
        try {
            block()
        } catch (e: IOException) {
            logger.warn(e) { "CSV log $action failed" }
        }
    }

    companion object {
        /** Numbers each run of the log; the screen's Clear button starts a new session. */
        @Volatile
        @JvmStatic
        var session: Int = 0
            private set

        @JvmStatic
        fun bumpSession() {
            session++
        }
    }
}
