package com.example.smartscanstruk.ui.main

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.swipeUp
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.matcher.IntentMatchers.hasComponent
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtra
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.smartscanstruk.R
import com.example.smartscanstruk.ui.validasi.ValidasiActivity
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainAndBottomSheetTest {

    @Before
    fun setUp() {
        Intents.init()
    }

    @After
    fun tearDown() {
        Intents.release()
    }

    /** Memverifikasi klik tombol 'Scan struk' membuka InputSourceBottomSheet beserta opsi galeri, kamera, dan manual. */
    @Test
    fun klikTombolScanStruk_menampilkanBottomSheetTambahStrukDanSemuaOpsi() {
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(allOf(withId(R.id.btn_scan_struk), withText(R.string.btn_scan_struk)))
                .check(matches(isDisplayed()))
                .perform(click())

            // Pastikan BottomSheet 'Tambah struk' terbuka penuh agar seluruh opsi terlihat di layar
            onView(withId(R.id.layout_bottom_sheet_root)).perform(swipeUp())

            onView(allOf(withId(R.id.tv_bottom_sheet_title), withText(R.string.title_tambah_struk)))
                .check(matches(isDisplayed()))
            onView(allOf(withId(R.id.tv_option_gallery_title), withText(R.string.option_gallery_title)))
                .check(matches(isDisplayed()))
            onView(allOf(withId(R.id.tv_option_camera_title), withText(R.string.option_camera_title)))
                .check(matches(isDisplayed()))
            onView(allOf(withId(R.id.tv_option_manual_title), withText(R.string.option_manual_title)))
                .check(matches(isDisplayed()))
        }
    }

    /** Memverifikasi pemilihan opsi isi manual pada BottomSheet membuka ValidasiActivity dalam mode manual. */
    @Test
    fun klikOpsiIsiManual_membukaValidasiActivityModeManual() {
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.btn_scan_struk)).perform(click())
            onView(withId(R.id.layout_bottom_sheet_root)).perform(swipeUp())
            onView(withId(R.id.card_option_manual)).perform(click())

            intended(
                allOf(
                    hasComponent(ValidasiActivity::class.java.name),
                    hasExtra(ValidasiActivity.EXTRA_IS_MANUAL, true)
                )
            )
        }
    }
}
