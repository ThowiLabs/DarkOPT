package com.thowilabs.darkopt

import android.content.Context
import kotlin.system.exitProcess

/**
 * Corre en un proceso con identidad shell (UID 2000) lanzado por Shizuku.
 * Solo ejecuta comandos de la lista blanca que construye la app; nunca
 * recibe texto libre del usuario.
 */
class ShellUserService(@Suppress("UNUSED_PARAMETER") context: Context) : IShellService.Stub() {

    override fun exec(command: String): String {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val output = process.inputStream.bufferedReader().readText()
            val error = process.errorStream.bufferedReader().readText()
            val code = process.waitFor()
            if (code == 0) output.ifBlank { "OK" } else "Error ($code): $error$output"
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    override fun destroy() {
        exitProcess(0)
    }
}
