package com.example.smartscanstruk

import android.app.Application
import com.example.smartscanstruk.data.local.AppDatabase
import com.example.smartscanstruk.data.repository.LocalStrukRepository
import com.example.smartscanstruk.data.repository.StrukRepository

/**
 * Application class utama SmartScan Struk.
 * Menyediakan satu instance [StrukRepository] berbasis Room ([LocalStrukRepository])
 * agar data hasil simpan di ValidasiActivity langsung tersinkron dengan Struk Saya dan DetailActivity.
 */
class SmartScanApplication : Application() {

    val strukRepository: StrukRepository by lazy {
        LocalStrukRepository(AppDatabase.getInstance(this))
    }

    fun getRepository(): StrukRepository = strukRepository
}
