package com.passforge.app

import android.app.Application
import com.passforge.app.data.AppPreferences
import com.passforge.app.data.EncryptedVaultDatabase
import com.passforge.app.data.VaultRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PassForgeApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var preferences: AppPreferences
        private set
    lateinit var database: EncryptedVaultDatabase
        private set
    lateinit var repository: VaultRepository
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        database = EncryptedVaultDatabase(this)
        repository = VaultRepository(this, database, preferences)
        appScope.launch {
            repository.initialize()
        }
    }
}
