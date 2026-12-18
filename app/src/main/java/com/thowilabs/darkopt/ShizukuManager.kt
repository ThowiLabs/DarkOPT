package com.thowilabs.darkopt

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.suspendCancellableCoroutine
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

enum class ShizukuState { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

object ShizukuManager {
    private const val REQUEST_CODE = 1001
    private var service: IShellService? = null
    private var connection: ServiceConnection? = null

    fun state(context: Context): ShizukuState {
        val installed = try {
            context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        if (!installed) return ShizukuState.NOT_INSTALLED
        if (!Shizuku.pingBinder()) return ShizukuState.NOT_RUNNING
        if (Shizuku.isPreV11()) return ShizukuState.NOT_RUNNING
        return if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            ShizukuState.READY
        } else {
            ShizukuState.NO_PERMISSION
        }
    }

    fun requestPermission() {
        if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
            Shizuku.requestPermission(REQUEST_CODE)
        }
    }

    /** Ejecuta un comando shell vía UserService; null si Shizuku no está listo. */
    suspend fun exec(command: String): String? {
        val svc = service ?: bind() ?: return null
        return try {
            svc.exec(command)
        } catch (_: Exception) {
            service = null
            null
        }
    }

    private suspend fun bind(): IShellService? = suspendCancellableCoroutine { cont ->
        if (!Shizuku.pingBinder()) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val args = Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShellUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shell")
            .version(BuildConfig.VERSION_CODE)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val svc = IShellService.Stub.asInterface(binder)
                service = svc
                if (cont.isActive) cont.resume(svc)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        connection = conn
        try {
            Shizuku.bindUserService(args, conn)
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }
}
