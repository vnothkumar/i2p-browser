package org.i2pbrowser.app

import android.content.Context
import android.widget.ArrayAdapter
import android.widget.Filter
import java.util.Locale

/**
 * Local-only autocomplete adapter backed strictly by in-memory session hosts
 * and the user's local .i2p host list. Zero network calls or search suggestions.
 */
class AddressAutocompleteAdapter(
    context: Context,
    private val hostProvider: () -> List<String>
) : ArrayAdapter<String>(context, android.R.layout.simple_dropdown_item_1line, mutableListOf()) {

    private val filteredItems = mutableListOf<String>()

    override fun getCount(): Int = filteredItems.size

    override fun getItem(position: Int): String = filteredItems[position]

    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val rawQuery = constraint?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            val strippedQuery = rawQuery
                .removePrefix("http://")
                .removePrefix("https://")
                .substringBefore('/')

            val allHosts = hostProvider()
                .map { it.lowercase(Locale.US) }
                .distinct()

            val matches = if (strippedQuery.isEmpty()) {
                allHosts
            } else {
                val prefixMatches = allHosts.filter { it.startsWith(strippedQuery) }
                val containsMatches = allHosts.filter {
                    !it.startsWith(strippedQuery) && it.contains(strippedQuery)
                }
                val combined = (prefixMatches + containsMatches).toMutableList()

                // Offer a direct .i2p completion if user typed a bare hostname without a dot
                if (!strippedQuery.contains('.') &&
                    !strippedQuery.any { it.isWhitespace() } &&
                    !I2pPolicy.isLoopbackHost(strippedQuery)
                ) {
                    val candidate = "$strippedQuery.i2p"
                    if (I2pPolicy.isValidI2pHost(candidate) && candidate !in combined) {
                        combined.add(0, candidate)
                    }
                }
                combined
            }

            return FilterResults().apply {
                values = matches.take(8)
                count = (values as List<*>).size
            }
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            filteredItems.clear()
            val items = results?.values as? List<String>
            if (items != null) {
                filteredItems.addAll(items)
            }
            notifyDataSetChanged()
        }
    }
}
