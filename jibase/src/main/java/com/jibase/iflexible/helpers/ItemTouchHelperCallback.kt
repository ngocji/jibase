package com.jibase.iflexible.helpers

import android.graphics.Canvas
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.Adapter
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.jibase.extensions.gone
import com.jibase.extensions.visible
import com.jibase.iflexible.utils.LayoutUtils
import java.util.Collections
import java.util.WeakHashMap

open class ItemTouchHelperCallback(val adapterCallBack: AdapterCallback) :
    ItemTouchHelper.Callback() {
    var longPressDragEnabled = false
    var handleDragEnabled = false
    var swipeEnabled = false

    val ALPHA_FULL = 1.0f
    var SWIPE_DURATION = 300L
    var DRAG_DURATION = 400L

    var SWIPE_THRESHOLD = 0.5f
    var MOVE_THRESHOLD = 0.5f
    var swipeFlags = -1

    /**
     * ViewHolders restored by [resetSwipe].
     *
     * After a successful swipe [ItemTouchHelper] keeps the finished `RecoverAnimation` in its
     * internal list (until the view is detached) and calls [onChildDraw] again on every draw with
     * the off-screen translation. Without this set the reset animation would be overwritten and
     * the item would jump back to the swiped state on the next frame.
     */
    private val resetSwipeHolders: MutableSet<RecyclerView.ViewHolder> =
        Collections.newSetFromMap(WeakHashMap<RecyclerView.ViewHolder, Boolean>())

    /** ItemTouchHelper attached by [FlexibleAdapter]; used by [resetSwipe] to drop its state. */
    internal var itemTouchHelper: ItemTouchHelper? = null

    /** RecyclerView this callback is attached to; used by [resetSwipe]. */
    internal var recyclerView: RecyclerView? = null

    /** True while an item is being dragged or swiped. */
    private var isActionRunning = false

    override fun isLongPressDragEnabled(): Boolean {
        return longPressDragEnabled
    }

    override fun isItemViewSwipeEnabled(): Boolean {
        return swipeEnabled;
    }

    override fun getMovementFlags(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder
    ): Int {
        this.recyclerView = recyclerView
        val layoutManager = recyclerView.layoutManager
        var dragFlags: Int
        var swipeFlags: Int
        // Set movement flags based on the Layout Manager and Orientation
        if (layoutManager is GridLayoutManager || layoutManager is StaggeredGridLayoutManager) {
            dragFlags =
                ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
            swipeFlags = 0
        } else if (LayoutUtils.getOrientation(recyclerView) == LinearLayoutManager.HORIZONTAL) {
            dragFlags = ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
            swipeFlags =
                if (this.swipeFlags > 0) this.swipeFlags else ItemTouchHelper.UP or ItemTouchHelper.DOWN
        } else {
            dragFlags = ItemTouchHelper.UP or ItemTouchHelper.DOWN
            swipeFlags =
                if (this.swipeFlags > 0) this.swipeFlags else ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        }
        // Disallow item swiping or dragging
        if (viewHolder is ViewHolderCallback) {
            val viewHolderCallback = viewHolder as ViewHolderCallback
            if (!viewHolderCallback.isDraggable()) dragFlags = 0
            if (!viewHolderCallback.isSwipeable()) swipeFlags = 0
        }
        return makeMovementFlags(dragFlags, swipeFlags)
    }

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean {
        if (!adapterCallBack.shouldMove(
                viewHolder.absoluteAdapterPosition,
                target.absoluteAdapterPosition
            )
        ) {
            return false
        }
        // Notify the adapter of the move
        adapterCallBack.onItemMove(
            viewHolder.absoluteAdapterPosition,
            target.absoluteAdapterPosition
        )
        return true
    }

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        if (viewHolder is ViewHolderCallback) {
            val viewHolderCallback = viewHolder as ViewHolderCallback
            if (viewHolderCallback.getFrontView().translationX != 0f)
                adapterCallBack.onItemSwiped(
                    viewHolder.absoluteAdapterPosition,
                    direction
                )
        }
    }

    override fun canDropOver(
        recyclerView: RecyclerView,
        current: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean {
        return true
    }

    override fun getAnimationDuration(
        recyclerView: RecyclerView,
        animationType: Int,
        animateDx: Float,
        animateDy: Float
    ): Long {
        return if (animationType == ItemTouchHelper.ANIMATION_TYPE_DRAG) DRAG_DURATION else SWIPE_DURATION
    }

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float {
        return SWIPE_THRESHOLD
    }

    override fun getMoveThreshold(viewHolder: RecyclerView.ViewHolder): Float {
        return MOVE_THRESHOLD
    }

    /**
     * Restores a swiped item to its original state: front view back to translation 0 and rear
     * views hidden.
     *
     * A swipe past [getSwipeThreshold] is considered a dismissal by [ItemTouchHelper]: the item
     * view is translated outside the RecyclerView and [ItemTouchHelper.Callback.clearView] is
     * **not** called. Because of that, if [AdapterCallback.onItemSwiped] does not remove the item,
     * it stays translated (the row looks blank) and the rear views remain visible.
     *
     * Call this method when you keep the item in the list, typically inside
     * `OnItemSwipeListener.onItemSwipe`:
     *
     * ```kotlin
     * override fun onItemSwipe(adapter: FlexibleAdapter<*>, position: Int, direction: Int) {
     *     doSomething(adapter.getItem(position))
     *     adapter.resetSwipe(position)
     * }
     * ```
     *
     * @param viewHolder the ViewHolder to restore
     * @param animate true to animate the item back, false to reset it immediately
     */
    fun resetSwipe(viewHolder: RecyclerView.ViewHolder, animate: Boolean = true) {
        val viewHolderCallback = viewHolder as? ViewHolderCallback ?: return
        val frontView = viewHolderCallback.getFrontView()
        val fromX = frontView.translationX
        val fromY = frontView.translationY

        // Skip the leftover dismiss animation while restoring (see resetSwipeHolders).
        resetSwipeHolders.add(viewHolder)
        // Drop the finished swipe animation kept by ItemTouchHelper. Otherwise it keeps
        // translating the item off-screen on every draw and a touch on the item restarts a swipe.
        val purged = purgeFinishedSwipe()

        frontView.animate().cancel()
        if (animate && (fromX != 0f || fromY != 0f)) {
            frontView.translationX = fromX
            frontView.translationY = fromY
            frontView.animate()
                .translationX(0f)
                .translationY(0f)
                .setDuration(SWIPE_DURATION)
                .withEndAction {
                    finishReset(viewHolder, viewHolderCallback, frontView)
                    if (!purged) purgeFinishedSwipe()
                }
                .start()
        } else {
            finishReset(viewHolder, viewHolderCallback, frontView)
            if (!purged) purgeFinishedSwipe()
        }
    }

    private fun finishReset(
        viewHolder: RecyclerView.ViewHolder,
        viewHolderCallback: ViewHolderCallback,
        frontView: View
    ) {
        viewHolder.itemView.alpha = ALPHA_FULL
        frontView.translationX = 0f
        frontView.translationY = 0f
        getDefaultUIUtil().clearView(frontView)
        setLayoutVisibility(viewHolderCallback, 0)
    }

    private fun purgeFinishedSwipe(): Boolean {
        if (isActionRunning) return false
        val helper = itemTouchHelper ?: return false
        val rv = recyclerView ?: return false
        if (!rv.isAttachedToWindow || rv.isComputingLayout) return false
        helper.attachToRecyclerView(null)
        helper.attachToRecyclerView(rv)
        return true
    }

    override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
        isActionRunning = actionState != ItemTouchHelper.ACTION_STATE_IDLE
        adapterCallBack.onActionStateChanged(viewHolder, actionState)
        // We only want the active item to change
        if (actionState != ItemTouchHelper.ACTION_STATE_IDLE) {
            // A new gesture starts on this holder: its old swipe animation was dropped by
            // ItemTouchHelper, so it can be drawn normally again.
            viewHolder?.let { resetSwipeHolders.remove(it) }
            if (viewHolder is ViewHolderCallback) {
                // Let the ViewHolder to know that this item is swiping or dragging
                val viewHolderCallback = viewHolder as ViewHolderCallback
                viewHolderCallback.onActionStateChanged(
                    viewHolder.absoluteAdapterPosition,
                    actionState
                )
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
                    ItemTouchHelper.Callback.getDefaultUIUtil()
                        .onSelected(viewHolderCallback.getFrontView())
                }
            }
        } else {
            super.onSelectedChanged(viewHolder, actionState)
        }
    }

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        resetSwipeHolders.remove(viewHolder)
        viewHolder.itemView.alpha = ALPHA_FULL
        if (viewHolder is ViewHolderCallback) {
            // Tell the view holder it's time to restore the idle state
            val viewHolderCallback = viewHolder as ViewHolderCallback
            getDefaultUIUtil().clearView(viewHolderCallback.getFrontView())
            // Hide Left or Right View
            setLayoutVisibility(viewHolderCallback, 0)
            viewHolderCallback.onItemReleased(viewHolder.absoluteAdapterPosition)
        }
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean
    ) {
        if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && viewHolder is ViewHolderCallback) {
            // ItemTouchHelper keeps replaying the finished (dismissed) swipe animation even after
            // resetSwipe(): skip it, otherwise the item is translated off-screen again.
            if (!isCurrentlyActive && resetSwipeHolders.contains(viewHolder)) return

            // Update visibility for RearViews - Convert to custom VH
            val viewHolderCallback = viewHolder as ViewHolderCallback
            val frontView = viewHolderCallback.getFrontView()

            // Orientation independent
            var dragAmount = dX
            if (dY != 0f) dragAmount = dY

            // Manage opening - Is Left or Right View?
            var swipingDirection = 0  //0 is to reset the frontView
            if (dragAmount > 0) {
                swipingDirection = ItemTouchHelper.RIGHT  //DOWN
            } else if (dragAmount < 0) {
                swipingDirection = ItemTouchHelper.LEFT  //TOP
            }

            setLayoutVisibility(viewHolderCallback, swipingDirection)
            // Translate the FrontView
            getDefaultUIUtil().onDraw(
                c,
                recyclerView,
                frontView,
                dX,
                dY,
                actionState,
                isCurrentlyActive
            )

        } else {
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
        }
    }

    /*------------------*/
    /*  Private method  */
    /*------------------*/

    open fun setLayoutVisibility(viewHolderCallback: ViewHolderCallback, swipeDirection: Int) {
        viewHolderCallback.getRearLeftView()?.apply {
            if (swipeDirection == ItemTouchHelper.RIGHT) visible() else gone()
        }
        viewHolderCallback.getRearRightView()?.apply {
            if (swipeDirection == ItemTouchHelper.LEFT) visible() else gone()
        }
    }

    /*------------------*/
    /* INNER INTERFACES */
    /*------------------*/


    interface AdapterCallback {
        /**
         * Called when the [ItemTouchHelper] first registers an item as being moved or swiped
         * or when has been released.
         *
         * Override this method to receive touch events with its state.
         *
         * @param viewHolder  the viewHolder touched
         * @param actionState one of [ItemTouchHelper.ACTION_STATE_SWIPE] or
         * [ItemTouchHelper.ACTION_STATE_DRAG] or
         * [ItemTouchHelper.ACTION_STATE_IDLE].
         */
        fun onActionStateChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int)

        /**
         * Evaluate if positions are compatible for swapping.
         *
         * @param fromPosition the start position of the moving item
         * @param toPosition   the potential target position of the moving item
         * @return true if the from-item is allowed to swap with the to-item
         */
        fun shouldMove(fromPosition: Int, toPosition: Int): Boolean

        /**
         * Called when an item has been dragged far enough to trigger a move. **This is called
         * every time an item is shifted**, and **not** at the end of a "drop" event.
         *
         * Implementations should call [Adapter.notifyItemMoved]
         * after adjusting the underlying data to reflect this move.
         *
         * @param fromPosition the start position of the moved item
         * @param toPosition   the resolved position of the moved item
         * @return true if the from-item has been swapped with the to-item
         */
        fun onItemMove(fromPosition: Int, toPosition: Int): Boolean

        /**
         * Called when an item has been dismissed by a swipe.
         *
         * Implementations should decide to call or not [Adapter.notifyItemRemoved]
         * after adjusting the underlying data to reflect this removal.
         *
         * @param position  the position of the item dismissed
         * @param direction the direction to which the ViewHolder is swiped
         */
        fun onItemSwiped(position: Int, direction: Int)
    }

    interface ViewHolderCallback {

        /**
         * @return true if the view is draggable, false otherwise
         */
        fun isDraggable(): Boolean

        /**
         * @return true if the view is swipeable, false otherwise
         */
        fun isSwipeable(): Boolean

        /**
         * On Swipe, override to return the Front View.
         *
         * Default is itemView.
         *
         * @return the item Front View
         */
        fun getFrontView(): View

        /**
         * On Swipe, override to return the Rear Left View.
         *
         * Default is null (no view).
         *
         * @return the Rear Left View
         */
        fun getRearLeftView(): View?

        /**
         * On Swipe, override to return the Rear Right View.
         *
         * Default is null (no view).
         *
         * @return the Rear Right View
         */
        fun getRearRightView(): View?

        /**
         * Called when the [ItemTouchHelper] first registers an item as being moved or swiped.
         * <br></br>Implementations should update the item view to indicate it's active state.
         *
         * [FlexibleViewHolder] class already provides an implementation to handle the
         * active state.
         *
         * @param position    the position of the item touched
         * @param actionState one of [ItemTouchHelper.ACTION_STATE_SWIPE] or
         * [ItemTouchHelper.ACTION_STATE_DRAG].
         * @see FlexibleViewHolder.onActionStateChanged
         */
        fun onActionStateChanged(position: Int, actionState: Int)

        /**
         * Called when the [ItemTouchHelper] has completed the move or swipe, and the active
         * item state should be cleared.
         *
         * [FlexibleViewHolder] class already provides an implementation to disable the
         * active state.
         *
         * @param position the position of the item released
         */
        fun onItemReleased(position: Int)
    }
}