package space.breixopd.atn

import android.app.Application
import space.breixopd.atn.library.LibraryStore

class AtnApp : Application() {
    internal val library by lazy { LibraryStore(this) }
}
