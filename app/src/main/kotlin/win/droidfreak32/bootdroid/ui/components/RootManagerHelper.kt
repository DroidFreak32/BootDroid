package win.droidfreak32.bootdroid.ui.components

import android.content.Context
import android.content.Intent

fun findRootManagerIntent(context: Context): Intent? {
    val candidates = listOf(
        "me.weishu.kernelsu",
        "com.rifsxd.ksunext",
        "me.bmax.apatch",
        "com.topjohnwu.magisk",
    )
    for (pkg in candidates) {
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return launch
        }
    }
    return null
}
