package com.cvlvky.cloudroll

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.cvlvky.cloudroll.backup.BackupScheduler
import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.images.ImageSupport
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.util.Notify

class App : Application(), SingletonImageLoader.Factory {
    /** Every picture in the app goes through this loader (formats, animation, memory cache). */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageSupport.newImageLoader(context)

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Db.init(this)
        Notify.createChannels(this)
        com.cvlvky.cloudroll.movies.Tmdb.init(this)
        Tg.init(this)
        BackupScheduler.update(this)
    }
}
