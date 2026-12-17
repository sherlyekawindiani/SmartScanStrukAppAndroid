package com.example.smartscanstruk.ui.validasi

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isChecked
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.isNotChecked
import androidx.test.espresso.matcher.ViewMatchers.isNotEnabled
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.smartscanstruk.R
import org.hamcrest.Matchers.allOf
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ValidasiUiTest {

    /** Memverifikasi tombol 'Simpan struk' terkunci sebelum checkbox konfirmasi dicentang dan aktif setelah dicentang. */
    @Test
    fun tombolSimpanStruk_berubahMenjadiAktifSetelahCheckboxKonfirmasiDicentang() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = ValidasiActivity.createManualIntent(context)

        ActivityScenario.launch<ValidasiActivity>(intent).use {
            // Sebelum dicentang: checkbox belum terpilih dan tombol 'Simpan struk' tidak aktif
            onView(
                allOf(
                    withId(R.id.cb_konfirmasi_data),
                    withText("Saya sudah memeriksa data di atas")
                )
            ).check(matches(allOf(isDisplayed(), isNotChecked())))

            onView(
                allOf(
                    withId(R.id.btn_simpan_struk),
                    withText("Simpan struk")
                )
            ).check(matches(allOf(isDisplayed(), isNotEnabled())))

            // Centang checkbox konfirmasi -> tombol 'Simpan struk' menjadi aktif
            onView(withId(R.id.cb_konfirmasi_data)).perform(click())

            onView(withId(R.id.cb_konfirmasi_data)).check(matches(isChecked()))
            onView(withId(R.id.btn_simpan_struk)).check(matches(isEnabled()))

            // Hilangkan centang kembali -> tombol 'Simpan struk' kembali non-aktif
            onView(withId(R.id.cb_konfirmasi_data)).perform(click())

            onView(withId(R.id.cb_konfirmasi_data)).check(matches(isNotChecked()))
            onView(withId(R.id.btn_simpan_struk)).check(matches(isNotEnabled()))
        }
    }
}
