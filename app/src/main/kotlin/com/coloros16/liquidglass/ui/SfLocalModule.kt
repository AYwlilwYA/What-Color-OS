package com.coloros16.liquidglass.ui

import android.content.Context
import com.coloros16.liquidglass.hook.HostVersion
import com.coloros16.liquidglass.hook.PosteffectArch
import com.coloros16.liquidglass.hook.VersionPool

internal object SfLocalModule {
    const val REGION_NOTE = "当前系统使用原生模糊区域和局部玻璃，无需安装合成器模块。旧版模块请停用后重启。"

    fun regionsOnly(context: Context): Boolean {
        val host = "com.android.systemui"
        return regionsOnly(VersionPool.query(host, HostVersion.hostVersionCode(context, host)).profile.posteffectArch)
    }

    fun regionsOnly(arch: PosteffectArch) = arch == PosteffectArch.PRE_AGSL || arch == PosteffectArch.UNKNOWN
}
