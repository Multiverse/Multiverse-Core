package org.mvplugins.multiverse.core.destination

import org.bukkit.Location
import org.mockbukkit.mockbukkit.entity.PlayerMock
import org.mvplugins.multiverse.core.TestWithMockBukkit
import org.mvplugins.multiverse.core.destination.core.*
import org.mvplugins.multiverse.core.world.LoadedMultiverseWorld
import org.mvplugins.multiverse.core.world.WorldManager
import org.mvplugins.multiverse.core.world.options.CreateWorldOptions
import java.util.Locale
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DestinationTest : TestWithMockBukkit() {

    private lateinit var worldManager: WorldManager
    private lateinit var destinationsProvider: DestinationsProvider
    private lateinit var world: LoadedMultiverseWorld
    private lateinit var player: PlayerMock
    private lateinit var respawnLocation: Location

    @BeforeTest
    fun setUp() {
        worldManager = serviceLocator.getActiveService(WorldManager::class.java).takeIf { it != null } ?: run {
            throw IllegalStateException("WorldManager is not available as a service") }
        destinationsProvider = serviceLocator.getActiveService(DestinationsProvider::class.java).takeIf { it != null } ?: run {
            throw IllegalStateException("DestinationsProvider is not available as a service") }

        world = worldManager.createWorld(CreateWorldOptions.worldName("world")).get()
        player = server.addPlayer("benji_0224")
        respawnLocation = Location(world.bukkitWorld.orNull, 5.0, 10.0, 5.0)
        player.setRespawnLocation(respawnLocation, true)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `Bed destination instance`() {
        assertTrue(destinationsProvider.getDestinationById("b") is BedDestination)
        val destination = destinationsProvider.parseDestination("b:benji_0224").get()
        assertTrue(destination is BedDestinationInstance)
        assertEquals(respawnLocation, destination.getLocation(server.addPlayer()).orNull)
        assertEquals("b:benji_0224", destination.toString())
        assertTrue(destination.isDeprecated)
        assertContains(destination.deprecationMessage.get().formatted(), "'&6r:benji_0224&e'")
    }

    @Test
    @Suppress("DEPRECATION")
    fun `Bed destination instance own player`() {
        val destination = destinationsProvider.parseDestination("b:playerbed").get()
        assertTrue(destination is BedDestinationInstance)
        assertEquals(respawnLocation, destination.getLocation(player).orNull)
        assertEquals("b:playerbed", destination.toString())
        assertTrue(destination.isDeprecated)
        assertContains(destination.deprecationMessage.get().formatted(), "'&6r:@self&e'")
    }

    @Test
    fun `Respawn destination instance`() {
        assertTrue(destinationsProvider.getDestinationById("r") is RespawnDestination)
        val destination = destinationsProvider.parseDestination("r:benji_0224").get()
        assertTrue(destination is RespawnDestinationInstance)
        assertEquals(respawnLocation, destination.getLocation(server.addPlayer()).orNull)
        assertEquals("r:benji_0224", destination.toString())
        assertFalse(destination.isDeprecated)
        assertTrue(destination.deprecationMessage.isEmpty)
    }

    @Test
    fun `Respawn destination instance own player`() {
        val destination = destinationsProvider.parseDestination("r:@self").get()
        assertTrue(destination is RespawnDestinationInstance)
        assertEquals(respawnLocation, destination.getLocation(player).orNull)
        assertEquals("r:@self", destination.toString())
        player.respawnLocation = null
        assertTrue(destination.getLocation(player).isEmpty)
    }

    @Test
    fun `Cannon destination instance`() {
        assertTrue(destinationsProvider.getDestinationById("ca") is CannonDestination)
        val destination = destinationsProvider.parseDestination("ca:world:1.2,2,3:10.5:9.5:5").orNull
        assertTrue(destination is CannonDestinationInstance)
        val expectedLocation = Location(world.bukkitWorld.orNull, 1.2, 2.0, 3.0, 9.5F, 10.5F)
        assertLocationEquals(expectedLocation, destination.getLocation(player).orNull)
        // todo: assert the Vector
        assertEquals("ca:world:1.2,2.0,3.0:10.5:9.5:5.0", destination.toString())
    }

    @Test
    fun `Exact destination instance`() {
        assertTrue(destinationsProvider.getDestinationById("e") is ExactDestination)
        val destination = destinationsProvider.parseDestination("e:world:1.2,2,3:10.5:9.5").orNull
        assertTrue(destination is ExactDestinationInstance)
        val expectedLocation = Location(world.bukkitWorld.orNull, 1.2, 2.0, 3.0, 9.5F, 10.5F)
        assertLocationEquals(expectedLocation, destination.getLocation(player).orNull)
        assertEquals("e:world:1.2,2.0,3.0:10.5:9.5", destination.toString())
    }

    @Test
    fun `Exact destination suggestions parse with a decimal comma locale`() {
        val exact = destinationsProvider.getDestinationById("e") as ExactDestination
        player.teleport(Location(world.bukkitWorld.orNull, 1.25, 64.0, -3.5, 9.5F, 10.5F))
        val previous = Locale.getDefault(Locale.Category.FORMAT)
        val suggestions = try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY)
            exact.suggestDestinations(player, null).map { it.parsableString() }
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, previous)
        }

        val coordinates = suggestions.filter { it.contains(',') }
        assertEquals(2, coordinates.size)
        coordinates.forEach { assertTrue(destinationsProvider.parseDestination(it).isSuccess, it) }
    }

    @Test
    fun `Exact destination instance with relative position`() {
        val destination = destinationsProvider.parseDestination("e:world:~1.5,2,~-3:10.5:~9.5").orNull
        assertTrue(destination is ExactDestinationInstance)
        val expectedLocation = Location(
            world.bukkitWorld.orNull,
            player.location.x + 1.5,
            2.0,
            player.location.z - 3.0,
            player.location.yaw + 9.5F,
            10.5F
        )
        assertLocationEquals(expectedLocation, destination.getLocation(player).orNull)
        assertEquals("e:world:~1.5,2.0,~-3.0:10.5:~9.5", destination.toString())
    }

    @Test
    fun `Exact destination instance from location`() {
        val exactDestination = serviceLocator.getActiveService(ExactDestination::class.java).takeIf { it != null } ?: run {
            throw IllegalStateException("ExactDestination is not available as a service") }

        val location = Location(world.bukkitWorld.orNull, 1.2, 2.0, 3.0, 9.5F, 10.5F)
        val destination = exactDestination.fromLocation(location)
        assertEquals(location, destination.getLocation(player).orNull)
        assertEquals("e:world:1.2,2.0,3.0:10.5:9.5", destination.toString())
    }

    @Test
    fun `Player destination instance`() {
        assertTrue(destinationsProvider.getDestinationById("pl") is PlayerDestination)
        val destination = destinationsProvider.parseDestination("pl:benji_0224").orNull
        assertTrue(destination is PlayerDestinationInstance)
        assertEquals(player.location, destination.getLocation(player).orNull)
        assertEquals("pl:benji_0224", destination.toString())
    }

    @Test
    fun `World destination instance`() {
        assertTrue(destinationsProvider.getDestinationById("w") is WorldDestination)
        val destination = destinationsProvider.parseDestination("w:world").orNull
        assertTrue(destination is WorldDestinationInstance)
        assertEquals(world.spawnLocation, destination.getLocation(player).orNull)
        assertEquals("w:world", destination.toString())
    }

    @Test
    fun `World destination instance without identifier`() {
        val destination = destinationsProvider.parseDestination("world").orNull
        assertTrue(destination is WorldDestinationInstance)
        assertEquals(world.spawnLocation, destination.getLocation(player).orNull)
        assertEquals("w:world", destination.toString())
    }

    @Test
    fun `World destination instance from alias name`() {
        world.setAlias("testalias")
        val destination = destinationsProvider.parseDestination("testalias").orNull
        assertTrue(destination is WorldDestinationInstance)
        assertEquals(world.spawnLocation, destination.getLocation(player).orNull)
        assertEquals("w:world", destination.toString())
    }

    @Test
    fun `Invalid destination instance`() {
        assertTrue(destinationsProvider.parseDestination("").isFailure)
        assertTrue(destinationsProvider.parseDestination("idk:world").isFailure)
        assertTrue(destinationsProvider.parseDestination("a:invalid-anchor").isFailure)
        assertTrue(destinationsProvider.parseDestination("b:invalid-bed").isFailure)
        assertTrue(destinationsProvider.parseDestination("r:invalid-player").isFailure)
        assertTrue(destinationsProvider.parseDestination("ca:invalid-cannon").isFailure)
        assertTrue(destinationsProvider.parseDestination("e:world:1,2,x").isFailure)
        assertTrue(destinationsProvider.parseDestination("e:world:1,2,3:").isFailure)
        assertTrue(destinationsProvider.parseDestination("pl:invalid-player").isFailure)
        assertTrue(destinationsProvider.parseDestination("w:invalid-world").isFailure)
        // todo: should we make invalid yaw for WorldDestination fail?
        // assertTrue(destinationsProvider.parseDestination("w:world:f").isEmpty)
    }
}
