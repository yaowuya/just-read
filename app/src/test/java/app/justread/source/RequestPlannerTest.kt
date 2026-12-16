package app.justread.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RequestPlannerTest {
    private val source = "https://books.example.org"

    @Test fun pageChoicePicksByPageAndClampsAtTheEnd() {
        val template = "https://books.example.org/list/<1,2,3>.html"
        assertEquals(
            "https://books.example.org/list/1.html",
            RequestPlanner.plan(source, template, mapOf("page" to "1")).url,
        )
        assertEquals(
            "https://books.example.org/list/2.html",
            RequestPlanner.plan(source, template, mapOf("page" to "2")).url,
        )
        assertEquals(
            "https://books.example.org/list/3.html",
            RequestPlanner.plan(source, template, mapOf("page" to "9")).url,
        )
        assertEquals(
            "https://books.example.org/list/1.html",
            RequestPlanner.plan(source, template).url,
        )
    }

    @Test fun pageChoiceCoexistsWithOptionsAndPlaceholders() {
        val request = RequestPlanner.plan(
            source,
            "https://books.example.org/list/<1,2>.html?q={{key}},{\"retry\":2}",
            mapOf("key" to "hello", "page" to "2"),
        )
        assertEquals("https://books.example.org/list/2.html?q=hello", request.url)
        assertEquals(2, request.retry)
    }

    @Test fun declaredRetryIsBoundedAndAbsentByDefault() {
        assertNull(RequestPlanner.plan(source, "$source/search?q={{key}}", mapOf("key" to "a")).retry)
        assertEquals(
            0,
            RequestPlanner.plan(source, "$source/search?q={{key}},{\"retry\":-1}", mapOf("key" to "a")).retry,
        )
        assertEquals(
            3,
            RequestPlanner.plan(source, "$source/search?q={{key}},{\"retry\":9}", mapOf("key" to "a")).retry,
        )
    }
}
