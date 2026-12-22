package org.opendroneid.android.log

import java.io.File

/** Whether sightings are written to a CSV log, and where. */
sealed interface CsvLogState {
    data object Off : CsvLogState

    /** The user turned it on, and the file is being opened. */
    data object Opening : CsvLogState

    data class Writing(val file: File) : CsvLogState

    /** The file couldn't be opened; see the log. */
    data object Failed : CsvLogState
}
