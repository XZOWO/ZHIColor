package com.naivety.zhicolor.ui.components.coui

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.CouiPageDefaults
import org.junit.Assert.assertEquals
import org.junit.Test

class ZhiCouiGroupGeometryTest {

    @Test
    fun resolveGroupPosition_handlesSingleAndMultiItemGroups() {
        assertEquals(GroupItemPosition.Single, resolveGroupPosition(0, 1))
        assertEquals(GroupItemPosition.Single, resolveGroupPosition(0, 0))

        assertEquals(GroupItemPosition.First, resolveGroupPosition(0, 2))
        assertEquals(GroupItemPosition.Last, resolveGroupPosition(1, 2))

        assertEquals(GroupItemPosition.First, resolveGroupPosition(0, 4))
        assertEquals(GroupItemPosition.Middle, resolveGroupPosition(1, 4))
        assertEquals(GroupItemPosition.Middle, resolveGroupPosition(2, 4))
        assertEquals(GroupItemPosition.Last, resolveGroupPosition(3, 4))
    }

    @Test
    fun edgePaddingAndMinHeight_followCouiGroupContract() {
        val baseV = CouiPageDefaults.contentPadding
        val baseH = CouiPageDefaults.rowPadding
        val baseMin = CouiPageDefaults.rowMinHeight

        val single = groupItemVerticalPadding(GroupItemPosition.Single)
        assertEquals(baseV, single.calculateTopPadding())
        assertEquals(baseV, single.calculateBottomPadding())
        assertEquals(baseH, single.calculateLeftPadding(LayoutDirection.Ltr))
        assertEquals(baseH, single.calculateRightPadding(LayoutDirection.Ltr))
        assertEquals(baseMin, groupItemMinHeight(GroupItemPosition.Single))

        val first = groupItemVerticalPadding(GroupItemPosition.First)
        assertEquals(baseV + 2.dp, first.calculateTopPadding())
        assertEquals(baseV, first.calculateBottomPadding())
        assertEquals(baseMin + 2.dp, groupItemMinHeight(GroupItemPosition.First))

        val middle = groupItemVerticalPadding(GroupItemPosition.Middle)
        assertEquals(baseV, middle.calculateTopPadding())
        assertEquals(baseV, middle.calculateBottomPadding())
        assertEquals(baseMin, groupItemMinHeight(GroupItemPosition.Middle))

        val last = groupItemVerticalPadding(GroupItemPosition.Last)
        assertEquals(baseV, last.calculateTopPadding())
        assertEquals(baseV + 2.dp, last.calculateBottomPadding())
        assertEquals(baseMin + 2.dp, groupItemMinHeight(GroupItemPosition.Last))
    }
}
