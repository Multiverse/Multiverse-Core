package org.mvplugins.multiverse.core.economy

import org.bukkit.ChatColor
import org.bukkit.Material
import org.mvplugins.multiverse.core.TestWithMockBukkit
import kotlin.test.*

class ItemEconomyTest : TestWithMockBukkit() {

    private lateinit var economist: MVEconomist

    @BeforeTest
    fun setUp() {
        economist = serviceLocator.getActiveService(MVEconomist::class.java).takeIf { it != null } ?: run {
            throw IllegalStateException("MVEconomist is not available as a service") }
    }

    @Test
    fun `Negative entry fee gives items and says they were deposited`() {
        val player = server.addPlayer()
        economist.payEntryFee(player, -5.0, Material.DIRT)

        assertTrue(player.inventory.contains(Material.DIRT, 5))
        assertEquals("5.0 DIRT has been deposited into your inventory.", ChatColor.stripColor(player.nextMessage()))
    }

    @Test
    fun `Positive entry fee takes items and says the player was charged`() {
        val player = server.addPlayer()
        player.inventory.addItem(org.bukkit.inventory.ItemStack(Material.DIRT, 8))
        economist.payEntryFee(player, 5.0, Material.DIRT)

        assertTrue(player.inventory.contains(Material.DIRT, 3))
        assertFalse(player.inventory.contains(Material.DIRT, 4))
        assertEquals("You have been charged 5.0 DIRT.", ChatColor.stripColor(player.nextMessage()))
    }
}
