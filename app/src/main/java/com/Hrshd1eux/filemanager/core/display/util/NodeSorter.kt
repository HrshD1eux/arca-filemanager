package com.Hrshd1eux.filemanager.core.display.util

import com.Hrshd1eux.filemanager.core.display.model.SortDirection
import com.Hrshd1eux.filemanager.core.display.model.SortField
import com.Hrshd1eux.filemanager.core.display.model.SortOrder
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode

object NodeSorter {

    private val NATURAL_NAME_COMPARATOR = Comparator<String> { a, b ->
        compareNatural(a, b)
    }

    fun sort(nodes: List<StorageNode>, order: SortOrder): List<StorageNode> {
        val baseComparator = when (order.field) {
            SortField.NAME -> compareBy(NATURAL_NAME_COMPARATOR) { it.name }
            SortField.SIZE -> compareBy<StorageNode> { it.size }.thenBy(NATURAL_NAME_COMPARATOR) { it.name }
            SortField.DATE -> compareBy<StorageNode> { it.lastModified }.thenBy(NATURAL_NAME_COMPARATOR) { it.name }
            SortField.TYPE -> compareBy<StorageNode> { it.extension() }.thenBy(NATURAL_NAME_COMPARATOR) { it.name }
        }

        val directedComparator = if (order.direction == SortDirection.DESCENDING) {
            baseComparator.reversed()
        } else {
            baseComparator
        }

        return if (order.foldersFirst) {
            val (folders, files) = nodes.partition { it.isDirectory }
            folders.sortedWith(directedComparator) + files.sortedWith(directedComparator)
        } else {
            nodes.sortedWith(directedComparator)
        }
    }

    private fun StorageNode.extension(): String {
        return if (isDirectory) "" else name.substringAfterLast('.', "").lowercase()
    }

    /**
     * Case-insensitive natural alphanumeric comparator ("file2.txt" < "file10.txt").
     */
    private fun compareNatural(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val la = a.length
        val lb = b.length

        while (ia < la && ib < lb) {
            val ca = a[ia]
            val cb = b[ib]

            if (ca.isDigit() && cb.isDigit()) {
                var endA = ia
                while (endA < la && a[endA].isDigit()) endA++
                var endB = ib
                while (endB < lb && b[endB].isDigit()) endB++

                val trimA = a.substring(ia, endA).trimStart('0')
                val trimB = b.substring(ib, endB).trimStart('0')
                if (trimA.length != trimB.length) {
                    return trimA.length.compareTo(trimB.length)
                }
                val numCmp = trimA.compareTo(trimB)
                if (numCmp != 0) return numCmp

                // Tie-break on leading-zero count (e.g., "02" vs "2")
                val rawLenCmp = (endA - ia).compareTo(endB - ib)
                if (rawLenCmp != 0) return rawLenCmp

                ia = endA
                ib = endB
            } else {
                val c1 = ca.lowercaseChar()
                val c2 = cb.lowercaseChar()
                if (c1 != c2) return c1.compareTo(c2)
                ia++
                ib++
            }
        }
        return la.compareTo(lb)
    }
}
