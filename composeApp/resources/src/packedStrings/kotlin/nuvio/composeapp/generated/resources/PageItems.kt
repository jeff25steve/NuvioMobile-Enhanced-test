@file:OptIn(org.jetbrains.compose.resources.InternalResourceApi::class)

package nuvio.composeapp.generated.resources

import org.jetbrains.compose.resources.ResourceItem

// The generator proves distinct paths before handing off a fresh array.
// Compose 1.13 selects from items.toList(). Copy directly without exposing
// the backing array, retaining the original iteration order and Set equality.
internal class PageItems(private val values: Array<ResourceItem>) : AbstractSet<ResourceItem>() {
    override fun toArray(): Array<Any?> = values.copyInto(arrayOfNulls<Any>(size))
    override val size get() = values.size
    override fun iterator() = values.iterator()
    override fun contains(element: ResourceItem) = element in values
}
