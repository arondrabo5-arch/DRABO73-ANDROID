package com.drabo73.vip.pronos.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.animation.AlphaAnimation
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.drabo73.vip.pronos.data.repository.PronoRepository
import com.drabo73.vip.pronos.databinding.ActivitySplashBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private var navigated = false
    private val navHandler = Handler(Looper.getMainLooper())
    private val navRunnable = Runnable { openMain() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val fadeIn = AlphaAnimation(0f, 1f).apply {
            duration = 260
            fillAfter = true
        }
        binding.ivLogo.startAnimation(fadeIn)
        binding.tvAppName.startAnimation(fadeIn)
        binding.tvSlogan.startAnimation(fadeIn)

        // Préchargement asynchrone non bloquant du cache disque / réseau Render dès l'ouverture
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val repo = PronoRepository()
                repo.loadDiskCachedMatches()
                repo.warmUpRenderConnection()
            } catch (_: Exception) {
            }
        }

        // Transition rapide (300 ms au lieu de 1800 ms) sans jamais bloquer l'accès à l'app
        navHandler.postDelayed(navRunnable, 300)
    }

    private fun openMain() {
        if (navigated || isFinishing) return
        navigated = true
        startActivity(Intent(this@SplashActivity, MainActivity::class.java))
        finish()
    }

    override fun onDestroy() {
        navHandler.removeCallbacks(navRunnable)
        super.onDestroy()
    }
}
