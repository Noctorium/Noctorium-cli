package app.noctorium.cli

import app.noctorium.diagnostics.CrashLog
import app.noctorium.settings.AppDirectories
import app.noctorium.update.AppVersion
import app.noctorium.update.Version
import kotlin.system.exitProcess

fun main(arguments: Array<String>) {
    CliHome.install()
    AppVersion.set(Version.parse(cliVersion))
    CrashLog.install("Noctorium CLI", "${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}, Java ${System.getProperty("java.version")}")
    val status = try {
        Commands.run(arguments.toList())
    } catch (error: Throwable) {
        CrashLog.fatal(error)
        error.printStackTrace()
        AppDirectories.resolve("crashes")?.let { folder ->
            System.err.println("\nNoctorium closed over this error. It is written down in $folder, without anything about you or your music.")
            System.err.println("To report it, put that file's text in a new issue: https://github.com/Noctorium/Noctorium-Installer/issues/new")
        }
        1
    }
    CrashLog.closed()
    exitProcess(status)
}
