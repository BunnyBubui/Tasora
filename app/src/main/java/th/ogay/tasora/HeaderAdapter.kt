package th.ogay.tasora

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

/**
 * One row that carries the home header (goal card, overview card, search, filters).
 * It sits first in the same RecyclerView as the task cards, so the whole page scrolls as one
 * and the cards get the full height of the screen. The view is created once and reused.
 */
class HeaderAdapter(private val view: View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    init { setHasStableIds(true) }

    override fun getItemCount() = 1
    override fun getItemId(position: Int) = 1L

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        (view.parent as? ViewGroup)?.removeView(view)
        return object : RecyclerView.ViewHolder(view) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
}
