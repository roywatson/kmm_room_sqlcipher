package com.roywatson.kmm_room_sqlcipher.android

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.roywatson.kmm_room_sqlcipher.android.ui.PetLogApp
import com.roywatson.kmm_room_sqlcipher.android.ui.theme.PetLogTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Keep pet data out of screenshots, screen recordings and the Recents thumbnail.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        val vault = (application as PetLogApplication).vault
        setContent {
            PetLogTheme {
                PetLogApp(vault)
            }
        }
    }
}
