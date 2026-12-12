package com.sphaira.browser.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.sphaira.browser.R
import com.sphaira.browser.browser.TabManager
import com.sphaira.browser.databinding.SheetTabGroupsBinding

sealed class TabSpace {
    data object Regular : TabSpace()
    data object Private : TabSpace()
    data class Group(val groupId: String) : TabSpace()
}

/**
 * Authentic iPhone Safari Tab Groups Sheet:
 * - Built-in spaces: Tabs (with count) & Private (icon only — zero count exposed!)
 * - Named user Tab Groups with tab count, active checkmark, and inline Rename / Ungroup / Close options
 * - "+ New Tab Group" creator in iOS Blue
 */
object SafariTabGroupsSheet {

    fun show(
        context: Context,
        tabManager: TabManager,
        currentSpace: TabSpace,
        isIncognitoLocked: Boolean,
        onSelectSpace: (TabSpace) -> Unit,
        onCreateGroup: (name: String) -> Unit,
        onRenameGroup: (groupId: String, newName: String) -> Unit,
        onUngroup: (groupId: String) -> Unit,
        onCloseGroup: (groupId: String) -> Unit,
    ) {
        val dialog = BottomSheetDialog(context)
        val binding = SheetTabGroupsBinding.inflate(LayoutInflater.from(context))
        val density = context.resources.displayMetrics.density
        val dp = { v: Int -> (v * density).toInt() }

        val primaryColor = ContextCompat.getColor(context, R.color.sph_text_primary)
        val secondaryColor = ContextCompat.getColor(context, R.color.sph_text_secondary)
        val mutedColor = ContextCompat.getColor(context, R.color.sph_text_muted)
        val iosBlue = ContextCompat.getColor(context, R.color.sph_ios_blue)
        val hairlineColor = ContextCompat.getColor(context, R.color.sph_hairline)

        binding.btnTabGroupsDismiss.setOnClickListener { dialog.dismiss() }

        fun makeHairline(): View = View(context).apply {
            setBackgroundColor(hairlineColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                maxOf(1, (0.5f * density).toInt()),
            ).apply { marginStart = dp(48) }
        }

        fun makeGroupCard(topMarginDp: Int = 0): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_elevated)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (topMarginDp > 0) topMargin = dp(topMarginDp)
            }
        }

        fun addSpaceRow(
            parent: LinearLayout,
            iconRes: Int,
            title: String,
            countLabel: String?,
            isSelected: Boolean,
            showLock: Boolean = false,
            onMore: (() -> Unit)? = null,
            onClick: () -> Unit,
        ) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_ios_row_ripple)
                setPadding(dp(14), dp(13), dp(12), dp(13))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            }

            row.addView(
                ImageView(context).apply {
                    setImageResource(iconRes)
                    imageTintList = ColorStateList.valueOf(if (isSelected) iosBlue else primaryColor)
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                        marginEnd = dp(14)
                    }
                }
            )

            row.addView(
                TextView(context).apply {
                    text = title
                    textSize = 15.5f
                    setTextColor(if (isSelected) iosBlue else primaryColor)
                    setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )

            if (showLock) {
                row.addView(
                    ImageView(context).apply {
                        setImageResource(R.drawable.ic_lock)
                        imageTintList = ColorStateList.valueOf(mutedColor)
                        layoutParams = LinearLayout.LayoutParams(dp(13), dp(13)).apply {
                            marginEnd = dp(8)
                        }
                    }
                )
            }

            if (!countLabel.isNullOrBlank()) {
                row.addView(
                    TextView(context).apply {
                        text = countLabel
                        textSize = 13.5f
                        setTextColor(secondaryColor)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { marginEnd = dp(8) }
                    }
                )
            }

            if (isSelected) {
                row.addView(
                    ImageView(context).apply {
                        setImageResource(R.drawable.ic_ios_check)
                        imageTintList = ColorStateList.valueOf(iosBlue)
                        layoutParams = LinearLayout.LayoutParams(dp(17), dp(17)).apply {
                            marginEnd = dp(if (onMore != null) 4 else 2)
                        }
                    }
                )
            }

            if (onMore != null) {
                row.addView(
                    ImageButton(context).apply {
                        setImageResource(R.drawable.ic_menu_more)
                        rotation = 90f
                        imageTintList = ColorStateList.valueOf(secondaryColor)
                        background = ContextCompat.getDrawable(context, R.drawable.bg_ios_row_ripple)
                        setPadding(dp(6), dp(6), dp(6), dp(6))
                        scaleType = ImageView.ScaleType.CENTER_INSIDE
                        layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                        setOnClickListener {
                            dialog.dismiss()
                            onMore()
                        }
                    }
                )
            }

            parent.addView(row)
        }

        // Card 1: Built-in Safari Spaces (Tabs + Private)
        val builtInCard = makeGroupCard()
        val ungroupedCount = tabManager.ungroupedRegularCount()
        addSpaceRow(
            parent = builtInCard,
            iconRes = R.drawable.ic_ios_tabs,
            title = context.getString(R.string.safari_tabs),
            countLabel = ungroupedCount.toString(),
            isSelected = currentSpace is TabSpace.Regular,
        ) {
            onSelectSpace(TabSpace.Regular)
        }

        builtInCard.addView(makeHairline())

        // Private space: NEVER expose Private tab count!
        addSpaceRow(
            parent = builtInCard,
            iconRes = R.drawable.ic_incognito,
            title = context.getString(R.string.incognito),
            countLabel = null,
            isSelected = currentSpace is TabSpace.Private,
            showLock = isIncognitoLocked && tabManager.hasIncognitoTabs(),
        ) {
            onSelectSpace(TabSpace.Private)
        }
        binding.tabGroupsContainer.addView(builtInCard)

        // Card 2: Named Safari Tab Groups (only if at least 1 group exists)
        val userGroups = tabManager.getTabGroups(incognito = false)
        if (userGroups.isNotEmpty()) {
            val groupsCard = makeGroupCard(topMarginDp = 12)
            userGroups.forEachIndexed { idx, group ->
                if (idx > 0) groupsCard.addView(makeHairline())
                val displayName = tabManager.getGroupDisplayName(group.id) { num ->
                    context.getString(R.string.tab_group_default_name, num)
                }
                val tabCount = tabManager.getTabsInGroup(group.id).size
                val isSelected = currentSpace is TabSpace.Group && currentSpace.groupId == group.id

                addSpaceRow(
                    parent = groupsCard,
                    iconRes = R.drawable.ic_folder,
                    title = displayName,
                    countLabel = tabCount.toString(),
                    isSelected = isSelected,
                    onMore = {
                        showGroupActions(
                            context = context,
                            groupId = group.id,
                            currentName = displayName,
                            onRename = onRenameGroup,
                            onUngroup = onUngroup,
                            onCloseGroup = onCloseGroup,
                        )
                    },
                ) {
                    onSelectSpace(TabSpace.Group(group.id))
                }
            }
            binding.tabGroupsContainer.addView(groupsCard)
        }

        // Card 3: "+ New Tab Group" CTA in iOS Blue
        val createCard = makeGroupCard(topMarginDp = 12)
        val createRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_ios_row_ripple)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener {
                dialog.dismiss()
                promptCreateGroup(context, onCreateGroup)
            }
        }
        createRow.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_plus)
                imageTintList = ColorStateList.valueOf(iosBlue)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(14) }
            }
        )
        createRow.addView(
            TextView(context).apply {
                text = context.getString(R.string.tab_group_new)
                textSize = 15.5f
                setTextColor(iosBlue)
                setTypeface(null, Typeface.BOLD)
            }
        )
        createCard.addView(createRow)
        binding.tabGroupsContainer.addView(createCard)

        FloatingSheetHelper.showDetached(dialog, binding.root)
    }

    fun promptCreateGroup(context: Context, onCreate: (String) -> Unit) {
        SphairaDialog.showInputs(
            context = context,
            title = context.getString(R.string.tab_group_new),
            fields = listOf(
                SphairaDialog.InputField(hint = context.getString(R.string.tab_group_name_hint))
            ),
            positiveLabel = context.getString(R.string.save),
            onSubmit = { values ->
                val name = values.firstOrNull()?.trim().orEmpty()
                if (name.isNotBlank()) {
                    onCreate(name)
                }
            },
        )
    }

    fun showGroupActions(
        context: Context,
        groupId: String,
        currentName: String,
        onRename: (String, String) -> Unit,
        onUngroup: (String) -> Unit,
        onCloseGroup: (String) -> Unit,
    ) {
        SphairaDialog.showActionList(
            context = context,
            title = currentName,
            options = listOf(
                SphairaDialog.ActionOption(context.getString(R.string.tab_group_rename)) {
                    SphairaDialog.showInputs(
                        context = context,
                        title = context.getString(R.string.tab_group_rename),
                        fields = listOf(
                            SphairaDialog.InputField(
                                hint = context.getString(R.string.tab_group_name_hint),
                                initialValue = currentName,
                            )
                        ),
                        positiveLabel = context.getString(R.string.save),
                        onSubmit = { values ->
                            val renamed = values.firstOrNull()?.trim().orEmpty()
                            if (renamed.isNotBlank()) onRename(groupId, renamed)
                        },
                    )
                },
                SphairaDialog.ActionOption(context.getString(R.string.tab_group_ungroup)) {
                    onUngroup(groupId)
                },
                SphairaDialog.ActionOption(
                    label = context.getString(R.string.tab_group_delete),
                    destructive = true,
                ) {
                    onCloseGroup(groupId)
                },
            ),
        )
    }
}
