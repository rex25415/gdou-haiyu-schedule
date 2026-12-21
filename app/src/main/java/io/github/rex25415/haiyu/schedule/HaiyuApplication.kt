package io.github.rex25415.haiyu.schedule

import android.app.Application
import io.github.rex25415.haiyu.schedule.data.AppStartup

/**
 * 进程入口（IR-02 最小安全异步启动）：
 * - 只在主线程「调度」启动加载，不在 onCreate 做任何磁盘 IO / 解码；
 * - 真正的主快照读取、旧 schema 迁移写回、安全快照摘要、单例构造都在 [AppStartup] 的 IO 协程里；
 * - UI 通过 `AppStartup.bootState` 先渲染无数据品牌壳，Ready 后才组合 AppLockGuard / HaiyuApp。
 */
class HaiyuApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppStartup.start(applicationContext)
    }
}
