package org.opendroneid.android.log

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Where CSV logs go, and what each new one is called:
 * `log_<model>_<device name>_<yyyy-MM-dd_HH-mm-ss.SSS>.csv`. Every function here touches the
 * disk: call them off the main thread.
 *
 * @param directories where to write, in order of preference; the first that exists or can be
 *   made is used.
 */
class CsvLogFiles(
    private val directories: List<File>,
    private val model: String = Build.MODEL,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    /** Opens a new log named after [deviceName], the phone's Bluetooth name. */
    @Throws(IOException::class)
    fun open(deviceName: String): Opened =
        newFile(deviceName).let { file -> Opened(file, LogWriter(file)) }

    private fun newFile(deviceName: String): File {
        val directory = directories.firstOrNull { it.isDirectory || it.mkdirs() }
            ?: throw IOException("No writable log directory")
        val stamp = SimpleDateFormat(TIMESTAMP_PATTERN, Locale.US).format(Date(clockMillis()))
        return File(directory, "log_${model}_${deviceName}_$stamp.csv")
    }

    class Opened(val file: File, val writer: LogWriter)

    companion object {
        private const val TIMESTAMP_PATTERN = "yyyy-MM-dd_HH-mm-ss.SSS"

        /** Documents/OpenDroneID, falling back to the app's own external files folder. */
        @Suppress("DEPRECATION") // getExternalStoragePublicDirectory: kept so logs stay where users find them today.
        fun forApp(context: Context): CsvLogFiles =
            CsvLogFiles(
                listOfNotNull(
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "OpenDroneID"),
                    context.applicationContext.getExternalFilesDir(null),
                ),
            )
    }
}
