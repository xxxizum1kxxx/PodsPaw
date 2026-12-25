package com.podspaw.xposed

import android.annotation.SuppressLint
import android.os.Build
import android.util.Log
import com.podspaw.protocol.NativeBridge
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

private const val TAG = "PodsPawXposed"

/**
 * Optional LSPosed / Vector module entry point (dormant on rootless devices).
 * Hooks `com.android.bluetooth` / `com.google.android.bluetooth` to apply LibrePods's
 * `libl2c_fcr_hook.so` patch (L2CAP FCR compatibility + optional VendorID spoofing).
 */
@SuppressLint("UnsafeDynamicallyLoadedCode")
class PodsXposedModule : XposedModule() {
    override fun onModuleLoaded(param: ModuleLoadedParam) {
        log(Log.INFO, TAG, "PodsPaw hook loaded in ${param.processName} (API $apiVersion)")
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (param.packageName != "com.android.bluetooth" && param.packageName != "com.google.android.bluetooth") {
            return
        }
        if (!param.isFirstPackage) return

        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: return
        val soName = "libl2c_fcr_hook.so"
        val candidates = buildList {
            add("${moduleApplicationInfo.sourceDir}!/lib/$abi/$soName")
            moduleApplicationInfo.splitSourceDirs?.forEach { add("$it!/lib/$abi/$soName") }
        }

        val loaded = candidates.any { path ->
            runCatching {
                System.load(path)
                log(Log.INFO, TAG, "Loaded $soName from $path")
                true
            }.getOrDefault(false)
        }
        if (!loaded) {
            log(Log.ERROR, TAG, "Could not load $soName from base or split APKs")
            return
        }

        val vendorIdHook = runCatching {
            getRemotePreferences("podspaw_settings").getBoolean("vendor_id_hook", false)
        }.getOrDefault(false)
        val applied = NativeBridge.trySetSdpHook(vendorIdHook, alreadyLoaded = true)
        log(Log.INFO, TAG, "Applied SDP VendorID hook=$vendorIdHook (success=$applied)")
    }
}
