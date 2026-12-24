package com.listshop.bff.services

import com.listshop.bff.data.model.TagTreeDescendantType
import com.listshop.bff.data.model.TagTreeDisplay
import com.listshop.bff.data.model.TagTreeNode
import com.listshop.bff.data.model.TagTreeNodeType
import com.listshop.bff.data.model.TagType
import com.listshop.bff.db.TagEntity

class TagTree {

    private val lookupDictionary : Map<String, TagTreeNode>
    private val BASE_GROUP_STRING = "0"

    constructor() {
        lookupDictionary = emptyMap()
    }

    constructor(tagList: List<TagEntity>)  {
        lookupDictionary = buildMap {
            // will fill in object based on passed list
            val baseTag = TagTreeDisplay(
                name = "All",
                id = BASE_GROUP_STRING,
                tagType = TagType.EMPTY
            )
            val baseNode = TagTreeNode(display = baseTag, parentId = "-99")
            put(BASE_GROUP_STRING, baseNode)

            for (tag in tagList) {
                val tagTreeNode = createOrUpdateNode(tag)
                // set node in parent
                addNodeToParent(tagTreeNode, tag.parentId ?: "-1")
            }

            // sift tags in each of the nodes
            siftNodes()

        }

    }



    fun isFilled(): Boolean {
        return lookupDictionary.size > 0
    }

    fun contentList(
        id: String,
        abbreviatedTo: Int? = null,
        nodeType: TagTreeNodeType = TagTreeNodeType.ALL,
        tagTypes: List<TagType>? = null,
        descendantType: TagTreeDescendantType = TagTreeDescendantType.ALL
    ): List<TagTreeDisplay> {
        val contentNode = lookupDictionary[id] ?: return emptyList()

        var simpleList : MutableList<TagTreeDisplay> = when (nodeType) {
            TagTreeNodeType.ALL -> {
                var allDisplays : MutableList<TagTreeDisplay>  = mutableListOf<TagTreeDisplay>()
                allDisplays.addAll(contentNode.descendantGroups(tagTypes, descendantType))
                allDisplays.addAll(contentNode.descendantTags(tagTypes, descendantType))
                allDisplays
            }
            TagTreeNodeType.GROUPS_ONLY -> contentNode.descendantGroups(tagTypes, descendantType)
            TagTreeNodeType.TAGS_ONLY -> contentNode.descendantTags(tagTypes, descendantType)
        }

        // sort
        sortList(simpleList, nodeType)

        // abbreviate
        if (abbreviatedTo != null && simpleList.isNotEmpty()) {
            val origSize = simpleList.size
            val requestedSize = abbreviatedTo ?:origSize
            val maxArray = minOf(requestedSize , origSize)

            val itemList = simpleList.take(maxArray).toMutableList()
            if (requestedSize < simpleList.size) {
                itemList.add(TagTreeDisplay(name = "Show All", id = "-1", tagType = TagType.EMPTY))
            }
            simpleList = itemList
        }

        return simpleList
    }

    private fun sortList(
        simpleList: MutableList<TagTreeDisplay>,
        nodeType: TagTreeNodeType
    ) {
        if (nodeType.equals(TagTreeNodeType.TAGS_ONLY)) {
            simpleList.sortWith(compareByDescending<TagTreeDisplay> { it.addedListCount }.thenBy { it.name })
        } else {
            simpleList.sortWith(compareBy<TagTreeDisplay> { it.name })
        }
    }






}

private fun MutableMap<String, TagTreeNode>.createOrUpdateNode(tag: TagEntity): TagTreeNode {
    val tagId = tag.externalId ?: "-1"
    val parentId = tag.parentId ?: "-1"
    if (containsKey(tagId)) {
        // node exists - update display
        var node = this[tagId]
        node?.display?.updateFromTag(tag)
        node?.parentId = parentId
    } else {
        // no node - create one
        val tagTreeDisplay = TagTreeDisplay.create(tag)
        val tagTreeNode = TagTreeNode(display = tagTreeDisplay, parentId = parentId)
        // set node in lookupDictionary
        this[tagId] = tagTreeNode
    }
    return this[tagId]!!
}

private fun MutableMap<String, TagTreeNode>.addNodeToParent(tagTreeNode: TagTreeNode, parentId: String) {
    // get parent node
    if (!containsKey(parentId)) {
        this[parentId] = TagTreeNode.empty()
    }
    val parentNode = this[parentId]!!

    // add node to raw children
    parentNode.addChild(tagTreeNode)
}

private fun MutableMap<String, TagTreeNode>.siftNodes() {
    this.entries.forEach { entry -> entry.value.processChildren() }
    this.entries.forEach { entry -> entry.value.rawChildren = emptyList() }
}
