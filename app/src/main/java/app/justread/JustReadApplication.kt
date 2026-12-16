package app.justread

import android.app.Application
import app.justread.data.LibraryRepository

class JustReadApplication : Application() {
    lateinit var repository: LibraryRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = LibraryRepository(this)
    }
}
