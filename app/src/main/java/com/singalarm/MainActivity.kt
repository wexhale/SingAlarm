package com.singalarm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
import com.singalarm.ui.AlarmApp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.singalarm.system.AlarmScheduler

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { AlarmScheduler.reconcile(this@MainActivity) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val palette=darkColorScheme(primary=Color(0xffa2f5da),onPrimary=Color(0xff14271d),
                background=Color(0xff101414),onBackground=Color(0xfff1f5f2),surface=Color(0xff1b2021),
                onSurface=Color(0xfff1f5f2),surfaceVariant=Color(0xff1c2022),onSurfaceVariant=Color(0xffaab5ae),
                outline=Color(0xff737e77),outlineVariant=Color(0xff303638),error=Color(0xffffaaa5))
            MaterialTheme(colorScheme=palette) {
                androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides palette.onBackground){AlarmApp()}
            }
        }
    }
}
