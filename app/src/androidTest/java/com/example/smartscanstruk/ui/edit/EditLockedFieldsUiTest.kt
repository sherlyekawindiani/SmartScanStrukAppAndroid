package com.example.smartscanstruk.ui.edit

import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.isNotEnabled
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.smartscanstruk.R
import com.example.smartscanstruk.SmartScanApplication
import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.StrukDraft
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matcher
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditLockedFieldsUiTest {

    private lateinit var app: SmartScanApplication
    private var seededStrukId: Long = -1L
    private val seededKode = "STR-UI-LOCK-01"

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        seededStrukId = runBlocking {
            app.getRepository().simpanStruk(
                StrukDraft(
                    kode = seededKode,
                    tanggal = System.currentTimeMillis() - 60_000L,
                    totalHarga = 45_000.0,
                    keterangan = "Belanja awal",
                    items = listOf(
                        BarangDraft(
                            nama = "Susu UHT",
                            quantity = 2,
                            harga = 22_500.0,
                            totalHarga = 45_000.0
                        )
                    )
                )
            )
        }
    }

    @After
    fun tearDown() {
        if (seededStrukId > 0L) {
            runBlocking {
                app.getRepository().hapusStruk(seededStrukId)
            }
        }
    }

    /** Memverifikasi field kode struk dan total harga terkunci (isNotEnabled), sedangkan keterangan dapat diubah. */
    @Test
    fun fieldKodeDanTotalTerkunci_sedangkanKeteranganDapatDiubah() {
        val intent = EditActivity.createIntent(
            context = app,
            strukId = seededStrukId,
            kode = seededKode
        )

        ActivityScenario.launch<EditActivity>(intent).use {
            // Tunggu pemuatan data dari Room selesai hingga field keterangan aktif
            waitUntilMatches(withId(R.id.et_edit_keterangan), isEnabled())

            // Kode struk dan total harga harus tetap dalam status terkunci
            onView(withId(R.id.et_edit_kode)).check(matches(isNotEnabled()))
            onView(withId(R.id.et_edit_kode)).check(matches(withText(seededKode)))
            onView(withId(R.id.et_edit_total)).check(matches(isNotEnabled()))
            onView(withId(R.id.btn_edit_foto_locked)).check(matches(isNotEnabled()))

            // Field keterangan dapat disunting oleh pengguna
            onView(withId(R.id.et_edit_keterangan)).check(matches(isEnabled()))
            onView(withId(R.id.et_edit_keterangan))
                .perform(replaceText("Belanja dapur revisi"), closeSoftKeyboard())
            onView(withId(R.id.et_edit_keterangan))
                .check(matches(withText("Belanja dapur revisi")))
        }
    }

    private fun waitUntilMatches(
        viewMatcher: Matcher<View>,
        assertionMatcher: Matcher<View>,
        timeoutMillis: Long = 3_000L
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        var lastError: Throwable? = null
        while (SystemClock.uptimeMillis() < deadline) {
            try {
                onView(viewMatcher).check(matches(assertionMatcher))
                return
            } catch (error: Throwable) {
                lastError = error
                SystemClock.sleep(50L)
            }
        }
        throw AssertionError("Timeout menunggu kondisi view terpenuhi", lastError)
    }
}
