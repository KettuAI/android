package sh.kettu.android.app

import android.app.Application
import android.content.res.Configuration
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import sh.kettu.android.system.Traces
import sh.kettu.android.ui.common.ClockText

/** Kettu Android 应用入口类，负责初始化全局 [AppModel] 并监听前后台切换。 */
class KettuApplication : Application() {
    lateinit var appModel: AppModel
        private set

    override fun onCreate() {
        super.onCreate()
        ClockText.follow(this)
        appModel = Traces.section(Traces.START_APP) { AppModel(applicationContext) }
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    appModel.onEnterForeground()
                }

                override fun onStop(owner: LifecycleOwner) {
                    appModel.onEnterBackground()
                }
            },
        )
    }

    /** The windows stay as they are when only the language changes, so the app draws them anew itself. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        appModel.redrawInLanguage()
    }
}
