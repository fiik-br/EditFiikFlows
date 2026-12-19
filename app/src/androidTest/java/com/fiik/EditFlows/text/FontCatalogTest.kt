package com.fiik.EditFlows.text

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FontCatalogTest {
    @Test
    fun allBundledFontsLoadThroughProvider() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val provider = TypefaceProvider(context)

        assertTrue("Esperado catálogo amplo de fontes", FontCatalog.all.size >= 30)
        val bundled = FontCatalog.all.filter { it.fontRes != 0 }
        assertTrue("Esperado pelo menos 20 fontes incluídas", bundled.size >= 20)
        bundled.forEach { option ->
            assertNotNull("Falha ao carregar ${option.displayName}", provider.typeface(option.id))
        }
    }
}
