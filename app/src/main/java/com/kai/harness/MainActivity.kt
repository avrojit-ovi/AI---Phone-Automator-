package com.kai.harness

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.kai.harness.ui.KaiRoot
import com.kai.harness.ui.PermissionStatus
import com.kai.harness.ui.theme.KaiTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KaiTheme {
                KaiRoot()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        PermissionStatus.refresh(this)
    }
}
