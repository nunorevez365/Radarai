// /android/app/src/main/java/pt/radarflip/app/MainActivity.kt
package pt.radarflip.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import pt.radarflip.app.ui.navigation.RadarFlipAppRoot
import pt.radarflip.app.ui.theme.RadarFlipTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as RadarFlipApplication
        setContent {
            RadarFlipTheme {
                RadarFlipAppRoot(container = app.container)
            }
        }
    }
}
