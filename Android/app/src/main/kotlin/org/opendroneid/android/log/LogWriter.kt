/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.log

import org.opendroneid.android.scan.Sighting
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Writes sightings to a CSV file in [CsvLogFormat], on a background thread. Lines are flushed at
 * most once a second, and on [close].
 *
 * @throws IOException when the file can't be opened.
 */
class LogWriter @Throws(IOException::class) constructor(file: File) {
    private val writer: BufferedWriter = file.bufferedWriter(Charsets.UTF_8)
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "csv-log") }
    private var lastFlushMillis = System.currentTimeMillis()

    init {
        write(CsvLogFormat.header)
    }

    /** Queues one line for [sighting]; [distanceM] is the distance to the drone when known. */
    fun log(sighting: Sighting, distanceM: Float?) = write(CsvLogFormat.row(session, sighting, distanceM))

    /** Writes what is queued and closes the file. Lines logged afterwards are dropped. */
    fun close() {
        if (executor.isShutdown.not()) {
            executor.execute { runCatchingIo("close") { writer.close() } }
            executor.shutdown()
            executor.awaitTermination(1, TimeUnit.SECONDS)
        }
    }

    private fun write(line: String) {
        if (executor.isShutdown.not()) {
            executor.execute {
                runCatchingIo("write") {
                    writer.write(line)
                    writer.newLine()
                    val now = System.currentTimeMillis()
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
            LOG.log(Level.WARNING, "CSV log $action failed", e)
        }
    }

    companion object {
        private val LOG = Logger.getLogger("LogWriter")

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
