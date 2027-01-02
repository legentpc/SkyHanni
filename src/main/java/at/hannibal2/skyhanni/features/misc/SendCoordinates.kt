package at.hannibal2.skyhanni.features.misc

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.config.ConfigUpdaterMigrator
import at.hannibal2.skyhanni.data.IslandGraphs
import at.hannibal2.skyhanni.events.SkyHanniTickEvent
import at.hannibal2.skyhanni.events.chat.SkyHanniChatEvent
import at.hannibal2.skyhanni.events.minecraft.SkyHanniRenderWorldEvent
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.ChatUtils
import at.hannibal2.skyhanni.utils.ColorUtils.toColor
import at.hannibal2.skyhanni.utils.LocationUtils
import at.hannibal2.skyhanni.utils.LocationUtils.distanceToPlayer
import at.hannibal2.skyhanni.utils.LorenzColor
import at.hannibal2.skyhanni.utils.LorenzVec
import at.hannibal2.skyhanni.utils.NumberUtil.addSeparators
import at.hannibal2.skyhanni.utils.RegexUtils.matchMatcher
import at.hannibal2.skyhanni.utils.SimpleTimeMark
import at.hannibal2.skyhanni.utils.SkyHanniLogger
import at.hannibal2.skyhanni.utils.render.WorldRenderUtils.drawColor
import at.hannibal2.skyhanni.utils.render.WorldRenderUtils.drawDynamicText
import at.hannibal2.skyhanni.utils.render.WorldRenderUtils.drawWaypointFilled
import at.hannibal2.skyhanni.utils.repopatterns.RepoPattern

@SkyHanniModule
object SendCoordinates {

    private val config get() = SkyHanniMod.feature.misc.patcherCoordsWaypoint
    private val waypoints = mutableListOf<SharedWaypoint>()
    private val logger = SkyHanniLogger("misc/send_coords")

    /**
     * REGEX-TEST: hannibal2: x: 2, y: 3, z: 4
     * REGEX-TEST: hannibal2: x: 2, y: 3, z: 4broken
     * REGEX-TEST: hannibal2: x: 2, y: 3, z: 4 extra text
     */
    private val coordinatePattern by RepoPattern.pattern(
        "misc.patchercoords.coords",
        "(?<playerName>.*): [xX]: (?<x>[0-9.-]+),? [yY]: (?<y>[0-9.-]+),? [zZ]: (?<z>[0-9.-]+(?: .*)?)",
    )

    @HandleEvent
    fun onChat(event: SkyHanniChatEvent.Allow) {
        if (!config.enabled) return

        val message = event.cleanMessage
        coordinatePattern.matchMatcher(message) {
            var description = group("playerName").split(" ").last()
            val x = group("x").toFloat()
            val y = group("y").toFloat()

            val end = group("z")
            val z = if (end.contains(" ")) {
                val split = end.split(" ")
                val extra = split.drop(1).joinToString(" ").take(50)
                description += " $extra"

                split.first().toFloat()
            } else end.toFloat()

            val waypoint = SharedWaypoint(
                location = LorenzVec(x, y, z),
                name = description.ifBlank { "Shared Waypoint" },
                time = System.currentTimeMillis() / 1000,
            )
            waypoints.add(waypoint)

            if (config.pathfinder) {
                pathfindTo(waypoint)
            } else if (IslandGraphs.currentIslandGraph?.any { it.enabled } == true) {
                sendPathfindAction(waypoint)
            }

            logger.log("got waypoint coords and username")
        }
    }

    private fun pathfindTo(waypoint: SharedWaypoint) {
        if (!config.enabled || waypoint !in waypoints) return
        val graph = IslandGraphs.currentIslandGraph ?: return
        if (graph.none { it.enabled }) return

        IslandGraphs.pathFind(
            location = waypoint.location,
            label = waypoint.name,
            color = config.color.toColor(),
            condition = { waypoint in waypoints },
        )
    }

    private fun sendPathfindAction(waypoint: SharedWaypoint) {
        ChatUtils.clickableChat(
            message = "Pathfind to ${waypoint.name}",
            onClick = { pathfindTo(waypoint) },
            hover = "§eClick to start pathfinding",
            expireAt = SimpleTimeMark.fromUnixSeconds(waypoint.time + config.duration),
            oneTimeClick = true,
        )
    }

    @HandleEvent(priority = HandleEvent.HIGH)
    fun onRenderWorld(event: SkyHanniRenderWorldEvent) {
        if (!config.enabled) return

        for (beacon in waypoints) {
            val location = beacon.location
            val distance = location.distanceToPlayer()
            val formattedDistance = distance.toInt().addSeparators()

            // TODO add chroma color support via config
            event.drawColor(location, LorenzColor.DARK_GREEN.toChromaColor(), alpha = 1f)
            event.drawWaypointFilled(location, config.color.toColor(), seeThroughBlocks = true, beacon = true)
            event.drawDynamicText(
                location,
                "§9${beacon.name} §e[${formattedDistance}m]",
                1.0,
                hideTooCloseAt = 0.0,
            )
        }
    }

    @HandleEvent
    private fun onTick(event: SkyHanniTickEvent) {
        if (!event.isMod(10)) return

        val location = LocationUtils.playerLocation()
        // removed beacon!
        waypoints.removeIf { System.currentTimeMillis() / 1000 > it.time + 5 && location.distanceIgnoreY(it.location) < 5 }

        // removed beacon after time!
        waypoints.removeIf { System.currentTimeMillis() / 1000 > it.time + config.duration }
    }

    @HandleEvent
    fun onWorldChange() {
        waypoints.clear()
        logger.log("Reset everything (world change)")
    }

    data class SharedWaypoint(val location: LorenzVec, val name: String, val time: Long)

    @HandleEvent
    fun onConfigFix(event: ConfigUpdaterMigrator.ConfigFixEvent) {
        event.move(39, "misc.patcherSendCoordWaypoint", "misc.patcherCoordsWaypoint.enabled")
    }
}
