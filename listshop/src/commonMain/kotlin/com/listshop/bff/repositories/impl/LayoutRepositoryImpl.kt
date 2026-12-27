package com.listshop.bff.repositories.impl

import com.listshop.bff.data.remote.ApiLayout
import com.listshop.bff.data.remote.ApiLayoutCategory
import com.listshop.bff.data.remote.ApiTag
import com.listshop.bff.db.ListshopDb
import com.listshop.bff.repositories.LayoutRepository
import com.listshop.bff.repositories.ListShopDatabase

class LayoutRepositoryImpl(
    private val listShopDatabase: ListShopDatabase
) : LayoutRepository {
    private val dbRef: ListshopDb = listShopDatabase.db

    override suspend fun replaceLayoutsLocally(layouts: List<ApiLayout>) {
        if (layouts.isEmpty() || layoutsInvalid(layouts) ) return
        dbRef.transaction {
            clearLayouts()
            layouts.forEach { insertLayoutWithCategories(it) }
        }
    }

    override suspend fun saveLayoutLocally(layout: ApiLayout) {
        dbRef.transaction { insertLayoutWithCategories(layout) }
    }

    private fun insertLayoutWithCategories(layout: ApiLayout) {
        for (category in layout.categories) {
            for (tag in category.tags) {
                dbRef.layoutDefinitionQueries.insertIntoLayoutCategoryMappingEntity(
                    category.externalId, tag.externalId
                )
            }
            insertLayoutCategory(layout.externalId.orEmpty(), category)
        }
        insertLayout(layout)
    }

    private fun layoutsInvalid(layouts: List<ApiLayout>): Boolean {
        return layouts.none { it.categories.isNotEmpty() }
    }

    private fun insertLayoutCategory(layoutId: String, cat: ApiLayoutCategory) {
        //MM add error or dont save if no external id
        dbRef.layoutDefinitionQueries
            .insertIntoLayoutCategoryEntity(
                name = cat.name ?: "",
                externalId = cat.externalId,
                layoutExternalId = layoutId,
                displayOrder = cat.displayOrder,
                isDefault = cat.isDefault
            )
    }

    private fun insertLayout(layout: ApiLayout) {
        dbRef.layoutDefinitionQueries
            .insertIntoLayoutEntity(
                name = layout.name,
                externalId = layout.externalId,
                isDefault = layout.isDefault,
                userId = layout.userId
            )
    }


    override suspend fun clearLayoutDataLocally() {
        dbRef.transaction { clearLayouts() }
    }

    private fun clearLayouts() {
        dbRef.layoutDefinitionQueries.removeAllLayoutCategoryMappingEntity()
        dbRef.layoutDefinitionQueries.removeAllLayoutCategoryEntities()
        dbRef.layoutDefinitionQueries.removeAllLayoutEntities()
    }

    override suspend fun saveCategoryMappingLocally(tag: ApiTag, category: ApiLayoutCategory) {
        dbRef.layoutDefinitionQueries
            .insertIntoLayoutCategoryMappingEntity(
                category.externalId,
                tag.externalId
            )
    }

    override suspend fun isProvisioned(): Boolean {

        return dbRef.layoutDefinitionQueries
            .countCategories().executeAsOne() > 0
    }

}
