package com.xscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xscanner.app.pdf.ImageOps
import com.xscanner.app.pdf.PageRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The path used on phones without Google Play services: photo, corners, document. */
@RunWith(AndroidJUnit4::class)
class ManualScanTest {
    @Test fun croppedPhotoBecomesAStraightPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val corners = listOf(PointF(.2f, .1f), PointF(.8f, .15f), PointF(.9f, .9f), PointF(.1f, .85f))
        val photo = File(context.cacheDir, "photo.jpg")
        val bitmap = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        val sheet = Path().apply { corners.forEachIndexed { i, p -> if (i == 0) moveTo(p.x * 1200, p.y * 1600) else lineTo(p.x * 1200, p.y * 1600) } }
        Canvas(bitmap).drawPath(sheet, Paint().apply { color = Color.RED })
        ImageOps.saveJpeg(bitmap, photo)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var vm: AppViewModel
            scenario.onActivity { vm = ViewModelProvider(it)[AppViewModel::class.java]; vm.photoForCrop(photo) }
            Thread.sleep(8_000) // Leaves the crop screen up long enough to be drawn.
            val before = vm.state.value.docs.size
            scenario.onActivity { vm.cropped(photo, corners, null) }
            val end = System.currentTimeMillis() + 60_000
            while (vm.stack.lastOrNull() !is Screen.Viewer && System.currentTimeMillis() < end) Thread.sleep(200)

            assertEquals(before + 1, vm.state.value.docs.size)
            val doc = vm.state.value.docs.last()
            val page = PageRenderer(vm.plain(doc)).use { it.render(0, 300) }
            // Only the red sheet is left: no black background in any corner.
            for (x in listOf(4, page.width - 5)) for (y in listOf(4, page.height - 5)) assertTrue(Color.red(page.getPixel(x, y)) > 180)
            vm.delete(listOf(doc))
        }
    }
}
