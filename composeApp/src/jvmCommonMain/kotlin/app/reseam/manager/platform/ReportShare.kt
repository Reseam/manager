package app.reseam.manager.platform

/** Hands a text report to the system share sheet, as a file named [fileName]. */
fun interface ReportShare {
    suspend fun share(fileName: String, text: String)
}
