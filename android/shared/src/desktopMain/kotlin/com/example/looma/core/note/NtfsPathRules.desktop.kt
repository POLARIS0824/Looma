package com.example.looma.core.note

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg

actual fun isLongPathSupported(): Boolean {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    if (!os.contains("win")) return true
    return runCatching {
        Advapi32Util.registryGetIntValue(
            WinReg.HKEY_LOCAL_MACHINE,
            "SYSTEM\\CurrentControlSet\\Control\\FileSystem",
            "LongPathsEnabled",
        ) == 1
    }.getOrDefault(false)
}
