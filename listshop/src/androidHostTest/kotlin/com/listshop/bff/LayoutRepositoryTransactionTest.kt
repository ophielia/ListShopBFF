package com.listshop.bff

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.listshop.analytics.Analytics
import com.listshop.analytics.initDummyAnalytics
import com.listshop.bff.data.remote.ApiLayout
import com.listshop.bff.data.remote.ApiLayoutCategory
import com.listshop.bff.data.remote.ApiLayoutTag
import com.listshop.bff.db.ListshopDb
import com.listshop.bff.repositories.ListShopDatabase
import com.listshop.bff.repositories.impl.LayoutRepositoryImpl
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class LayoutRepositoryTransactionTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val analytics = initDummyAnalytics(object : Analytics {
        override fun sendEvent(eventName: String, eventArgs: Map<String, Any>) = Unit
    })
    private val database = ListShopDatabase(driver, analytics.listShopAnalytics)
    private val repository = LayoutRepositoryImpl(database)

    @BeforeTest
    fun createSchema() {
        ListshopDb.Schema.create(driver)
    }

    @AfterTest
    fun close() = driver.close()

    private fun layout(id: String): ApiLayout {
        val tag = ApiLayoutTag("tag-$id", "Apples")
        val category = ApiLayoutCategory("Fruit", "category-$id", tags = listOf(tag))
        return ApiLayout("Layout $id", id, categories = listOf(category))
    }

    private fun assertStored(vararg ids: String) {
        val queries = database.db.layoutDefinitionQueries
        assertEquals(
            ids.toList(),
            queries.selectAllLayoutEntities().executeAsList().map { it.externalId }.sortedBy { it })
        val categories = queries.selectAllLayoutCategoryEntities().executeAsList()
        assertEquals(
            ids.map { "category-$it" to it },
            categories.map { it.externalId to it.layoutExternalId }.sortedBy { it.first })
        val mappings = driver.executeQuery(
            null,
            "SELECT categoryExternalId, tagExternalId FROM LayoutCategoryMappingEntity ORDER BY categoryExternalId",
            { cursor ->
                val rows = buildList {
                    while (cursor.next().value) add(cursor.getString(0) to cursor.getString(1))
                }
                QueryResult.Value(rows)
            }, 0
        ).value
        assertEquals(ids.map { "category-$it" to "tag-$it" }, mappings)
    }

    @Test
    fun successfulReplacementCommitsAllThreeTables() = runTest {
        repository.saveLayoutLocally(layout("old"))
        repository.replaceLayoutsLocally(listOf(layout("a"), layout("b")))
        assertStored("a", "b")
    }

    @Test
    fun secondLayoutFailureRollsBackDeletesAndPartialInserts() = runTest {
        repository.saveLayoutLocally(layout("old"))
        // ABORT rejects just this statement. The repository must roll back the batch.
        driver.execute(
            null, """
            CREATE TRIGGER reject_second BEFORE INSERT ON LayoutEntity
            WHEN NEW.externalId = 'b'
            BEGIN SELECT RAISE(ABORT, 'second layout rejected'); END
        """.trimIndent(), 0
        )

        val failure = assertFails {
            repository.replaceLayoutsLocally(listOf(layout("a"), layout("b")))
        }
        assertContains(failure.message.orEmpty(), "second layout rejected")
        assertStored("old")
    }
}
