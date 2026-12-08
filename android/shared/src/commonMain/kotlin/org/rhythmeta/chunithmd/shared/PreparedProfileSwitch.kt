package org.rhythmeta.chunithmd.shared

class PreparedProfileSwitch(
    val encodedSnapshot: ByteArray,
    val snapshotJson: String,
    val playRecords: List<ScoreRecord>,
    val chartProgress: Map<String, ChartProgress>,
    val best: List<BestTableEntry>,
    val rating: Double,
)
