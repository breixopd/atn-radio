package space.breixopd.atn

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import space.breixopd.atn.ui.AtnApp
import space.breixopd.atn.ui.theme.AtnBlack
import space.breixopd.atn.ui.theme.AtnTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            AtnTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = AtnBlack) {
                    AtnApp()
                }
            }
        }
    }
}
