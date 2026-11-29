package app.streamforge.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneLogicTest {

    private fun layer(
        id: Long, name: String = "L$id", kind: String = "text",
        x: Float = .1f, y: Float = .1f, w: Float = .3f, h: Float = .2f
    ) = SceneLayer(id, name, kind, x = x, y = y, width = w, height = h)

    private fun scene(id: Long, name: String, vararg layers: SceneLayer) = SceneModel(id, name, layers.toList())

    // ---- numbers & names -------------------------------------------------------------------

    @Test fun normalizeAngleWrapsIntoHalfOpenRange() {
        assertEquals(-170f, normalizeAngle(190f), 1e-4f)
        assertEquals(170f, normalizeAngle(-190f), 1e-4f)
        assertEquals(180f, normalizeAngle(180f), 1e-4f)
        assertEquals(180f, normalizeAngle(540f), 1e-4f)
        assertEquals(0f, normalizeAngle(Float.NaN), 1e-4f)
    }

    @Test fun snapRotationGoesToQuarterTurns() {
        assertEquals(0f, snapRotation(44f), 1e-4f)
        assertEquals(90f, snapRotation(100f), 1e-4f)
        assertEquals(-90f, snapRotation(-100f), 1e-4f)
        assertEquals(180f, snapRotation(200f), 1e-4f)
    }

    @Test fun uniqueNameAvoidsCollisionsCaseInsensitively() {
        assertEquals("Cam 2", uniqueName("Cam", "x", listOf("cam")))
        assertEquals("Cam 3", uniqueName("Cam", "x", listOf("Cam", "Cam 2")))
        assertEquals("fallback", uniqueName("   ", "fallback", emptyList()))
        assertEquals("A B", uniqueName("  A   B ", "x", emptyList()))
        assertTrue(uniqueName("x".repeat(60), "y", emptyList()).length <= MAX_NAME_LENGTH)
        assertTrue(uniqueName("x".repeat(60), "y", listOf("x".repeat(MAX_NAME_LENGTH))).length <= MAX_NAME_LENGTH)
    }

    @Test fun copyNameNeverStacksCopyCopy() {
        assertEquals("Intro copy", copyName("Intro", listOf("Intro")))
        assertEquals("Intro copy 2", copyName("Intro copy", listOf("Intro", "Intro copy")))
    }

    @Test fun freshIdSkipsZeroAndTakenIds() {
        val seen = mutableSetOf(5L)
        assertEquals(6L, freshId(seen, sequentialIds(5L)))
        assertTrue(6L in seen)
        val zeroFirst = sequentialIds(0L)
        assertNotEquals(0L, freshId(mutableSetOf(), zeroFirst))
    }

    @Test fun sceneIdsAreStrictlyIncreasing() {
        var last = SceneIds.next()
        repeat(1000) {
            val next = SceneIds.next()
            assertTrue(next > last)
            last = next
        }
    }

    // ---- sanitising ------------------------------------------------------------------------

    @Test fun sanitizeLayerClampsEverything() {
        val messy = SceneLayer(
            1L, "  ", "text", x = 2f, y = Float.NaN, width = 5f, height = -1f,
            opacity = 3f, rotation = 450f, cropLeft = 2f, cropRight = -1f, fps = 999, soundVolume = 9f,
            scaleMode = "weird", cameraFacing = "sideways"
        )
        val clean = sanitizeLayer(messy)
        assertEquals("Text", clean.name)
        assertEquals(1f, clean.width, 1e-6f)
        assertEquals(MIN_LAYER_HEIGHT, clean.height, 1e-6f)
        assertEquals(0f, clean.x, 1e-6f)
        assertTrue(clean.y in 0f..(1f - clean.height))
        assertEquals(1f, clean.opacity, 1e-6f)
        assertEquals(90f, clean.rotation, 1e-4f)
        assertEquals(60, clean.fps)
        assertEquals(1f, clean.soundVolume, 1e-6f)
        assertEquals(SCALE_STRETCH, clean.scaleMode)
        assertEquals("front", clean.cameraFacing)
        assertTrue(clean.cropRight >= clean.cropLeft + .02f - 1e-6f)
    }

    @Test fun sanitizeLayerIsIdempotent() {
        val once = sanitizeLayer(layer(1, x = .95f, w = .3f))
        assertEquals(once, sanitizeLayer(once))
    }

    @Test fun sanitizeScenesNeverReturnsEmptyAndRepairsIds() {
        val fromEmpty = sanitizeScenes(emptyList(), sequentialIds(5000))
        assertEquals(1, fromEmpty.size)

        val dupes = sanitizeScenes(listOf(scene(1, "A", layer(7), layer(7)), scene(1, "A")), sequentialIds(5000))
        assertEquals(listOf("A", "A 2"), dupes.map { it.name })
        assertEquals(2, dupes.map { it.id }.toSet().size)
        assertTrue(dupes.all { it.id != 0L })
        val layerIds = dupes[0].layers.map { it.id }
        assertEquals(layerIds.size, layerIds.toSet().size)
    }

    @Test fun sanitizeScenesEnforcesLimits() {
        val manyLayers = scene(1, "Big", *Array(MAX_LAYERS + 5) { layer(it + 1L, name = "L${it + 1}") })
        assertEquals(MAX_LAYERS, sanitizeScenes(listOf(manyLayers)).first().layers.size)
        val manyScenes = (1..MAX_SCENES + 4).map { scene(it.toLong(), "S$it") }
        assertEquals(MAX_SCENES, sanitizeScenes(manyScenes).size)
    }

    // ---- JSON ------------------------------------------------------------------------------

    @Test fun jsonRoundTripKeepsEverything() {
        val original = listOf(
            scene(1, "Main", layer(10, kind = "screen", x = 0f, y = 0f, w = 1f, h = 1f).copy(locked = true), layer(11, kind = "camera", x = .6f, y = .6f, w = .3f, h = .3f).copy(rotation = 90f, flipH = true, scaleMode = SCALE_FIT)),
            scene(2, "BRB", layer(20, kind = "text").copy(text = "Back soon", visible = false, opacity = .5f))
        )
        val decoded = decodeScenes(encodeScenes(original))
        assertFalse(decoded.damaged)
        assertFalse(decoded.failed)
        assertEquals(original, decoded.scenes)
    }

    @Test fun blankInputIsAFreshInstallNotDamage() {
        val result = decodeScenes("")
        assertFalse(result.damaged)
        assertFalse(result.failed)
        assertEquals(1, result.scenes.size)
        assertEquals(1, decodeScenes(null).scenes.size)
    }

    @Test fun corruptJsonFallsBackToDefaults() {
        val result = decodeScenes("this is {{ not json")
        assertTrue(result.failed)
        assertTrue(result.damaged)
        assertEquals(defaultScenes().size, result.scenes.size)
    }

    @Test fun partlyBrokenJsonKeepsTheGoodScenes() {
        val result = decodeScenes("""[1, {"id":2,"name":"X","layers":[]}]""")
        assertTrue(result.damaged)
        assertFalse(result.failed)
        assertEquals(listOf("X"), result.scenes.map { it.name })
    }

    @Test fun wrappedObjectFormatIsAccepted() {
        val result = decodeScenes("""{"scenes":[{"id":3,"name":"W","layers":[]}]}""")
        assertEquals(listOf("W"), result.scenes.map { it.name })
    }

    @Test fun oldSavesWithoutNewKeysGetSafeDefaults() {
        val old = """[{"id":1,"name":"S","layers":[{"id":9,"name":"Cam","kind":"camera"},{"id":10,"name":"Clip","kind":"video"}]}]"""
        val layers = decodeScenes(old).scenes.first().layers
        assertEquals(2, layers.size)
        assertFalse(layers[0].flipH)
        assertEquals(SCALE_STRETCH, layers[0].scaleMode)
        assertEquals(0, layers[1].fps)
    }

    // ---- migration -------------------------------------------------------------------------

    @Test fun migrationMakesGameCaptureFullScreen() {
        val old = listOf(scene(1, "S", layer(1, kind = "screen", x = .3f, y = .3f, w = .2f, h = .2f)))
        val screen = migrateScenes(old, fromVersion = 1, migrateVideoFps = false).first().layers.first()
        assertEquals(0f, screen.x, 1e-6f)
        assertEquals(1f, screen.width, 1e-6f)
        assertEquals(1f, screen.height, 1e-6f)
    }

    @Test fun migrationResetsLegacyDefaultNames() {
        val legacy = listOf("Starting Soon", "Gameplay", "BRB", "Ending").mapIndexed { i, n -> scene(i + 1L, n) }
        val migrated = migrateScenes(legacy, fromVersion = 2, migrateVideoFps = false)
        assertEquals(listOf("Default"), migrated.map { it.name })
        val untouched = migrateScenes(legacy, fromVersion = 3, migrateVideoFps = false)
        assertEquals(4, untouched.size)
    }

    @Test fun migrationCanResetVideoFps() {
        val old = listOf(scene(1, "S", layer(1, kind = "video").copy(fps = 5)))
        assertEquals(0, migrateScenes(old, SCENE_SCHEMA_VERSION, migrateVideoFps = true).first().layers.first().fps)
    }

    // ---- scene list operations -------------------------------------------------------------

    @Test fun lastSceneCanNeverBeDeleted() {
        val one = listOf(scene(1, "A"))
        assertEquals(one, deleteScene(one, 0))
        val two = listOf(scene(1, "A"), scene(2, "B"))
        assertEquals(listOf("B"), deleteScene(two, 0).map { it.name })
        assertEquals(two, deleteScene(two, 9))
    }

    @Test fun indexAfterDeleteKeepsPointerValid() {
        assertEquals(1, indexAfterDelete(2, 1, 2))
        assertEquals(0, indexAfterDelete(1, 1, 2))
        assertEquals(0, indexAfterDelete(0, 1, 2))
        assertEquals(0, indexAfterDelete(0, 0, 1))
        assertEquals(0, indexAfterDelete(3, 1, 0))
    }

    @Test fun moveSceneKeepsFollowingTheSameScene() {
        val list = listOf(scene(1, "A"), scene(2, "B"), scene(3, "C"))
        val movedActive = moveScene(list, 0, 2, current = 0)
        assertEquals(listOf("B", "C", "A"), movedActive.scenes.map { it.name })
        assertEquals(2, movedActive.index)
        val other = moveScene(list, 0, 2, current = 1)
        assertEquals(0, other.index)
        val clamped = moveScene(list, 0, 99, current = 0)
        assertEquals(listOf("B", "C", "A"), clamped.scenes.map { it.name })
        assertEquals(list, moveScene(list, 7, 0, current = 1).scenes)
    }

    @Test fun duplicateSceneDeepCopiesWithFreshIds() {
        val list = listOf(scene(1, "A", layer(10), layer(11)), scene(2, "B"))
        val result = duplicateScene(list, 0, sequentialIds(100))
        assertEquals(3, result.scenes.size)
        assertEquals(1, result.index)
        val copy = result.scenes[1]
        assertEquals("A copy", copy.name)
        assertTrue(copy.id !in listOf(1L, 2L))
        assertTrue(copy.layers.map { it.id }.none { it == 10L || it == 11L })
        assertEquals(2, copy.layers.map { it.id }.toSet().size)
    }

    @Test fun sceneLimitsAreRespected() {
        val full = (1..MAX_SCENES).map { scene(it.toLong(), "S$it") }
        assertFalse(canAddScene(full))
        assertEquals(full, appendScene(full, scene(999, "Extra")))
        assertEquals(full, duplicateScene(full, 0).scenes)
    }

    @Test fun appendAndRenameKeepNamesUnique() {
        val list = listOf(scene(1, "A"), scene(2, "B"))
        assertEquals(listOf("A", "B", "A 2"), appendScene(list, scene(3, "A")).map { it.name })
        assertEquals("B 2", renameScene(list, 0, "B")[0].name)
        assertEquals("A", renameScene(list, 0, "   ")[0].name)
        assertEquals(list, renameScene(list, 5, "Z"))
    }

    // ---- layer operations ------------------------------------------------------------------

    @Test fun reorderLayerMovesWithinBounds() {
        val layers = listOf(layer(1), layer(2), layer(3))
        assertEquals(listOf(2L, 1L, 3L), reorderLayer(layers, 1, LayerOrder.Forward).map { it.id })
        assertEquals(listOf(2L, 3L, 1L), reorderLayer(layers, 1, LayerOrder.Front).map { it.id })
        assertEquals(listOf(3L, 1L, 2L), reorderLayer(layers, 3, LayerOrder.Back).map { it.id })
        assertEquals(layers, reorderLayer(layers, 1, LayerOrder.Backward))
        assertEquals(layers, reorderLayer(layers, 3, LayerOrder.Forward))
        assertEquals(layers, reorderLayer(layers, 42, LayerOrder.Front))
    }

    @Test fun deletingTheSelectedLayerClearsSelection() {
        val layers = listOf(layer(1), layer(2))
        val remaining = deleteLayer(layers, 2)
        assertEquals(listOf(1L), remaining.map { it.id })
        assertEquals(NO_SELECTION, fixSelection(remaining, 2))
        assertEquals(1L, fixSelection(remaining, 1))
    }

    @Test fun duplicateLayerInsertsNudgedUnlockedCopy() {
        val layers = listOf(layer(1, name = "Cam").copy(locked = true), layer(2))
        val (updated, newId) = duplicateLayer(layers, 1, sequentialIds(500))
        assertNotNull(newId)
        assertEquals(3, updated.size)
        val copy = updated[1]
        assertEquals(newId, copy.id)
        assertEquals("Cam copy", copy.name)
        assertFalse(copy.locked)
        assertEquals(layers[0].x + .03f, copy.x, 1e-5f)
        val (same, none) = duplicateLayer(layers, 99)
        assertNull(none)
        assertEquals(layers, same)
    }

    @Test fun layerLimitStopsAppendAndDuplicate() {
        val full = (1..MAX_LAYERS).map { layer(it.toLong(), name = "L$it") }
        assertFalse(canAddLayer(full))
        assertEquals(full, appendLayer(full, layer(999)))
        assertNull(duplicateLayer(full, 1).second)
    }

    @Test fun appendLayerGivesUniqueNameAndId() {
        val layers = listOf(layer(1, name = "Text"))
        val appended = appendLayer(layers, layer(1, name = "Text"), sequentialIds(70))
        assertEquals(2, appended.size)
        assertEquals("Text 2", appended[1].name)
        assertNotEquals(appended[0].id, appended[1].id)
    }

    @Test fun renameLayerIsUnique() {
        val layers = listOf(layer(1, name = "A"), layer(2, name = "B"))
        assertEquals("B 2", renameLayer(layers, 1, "B")[0].name)
        assertEquals(layers, renameLayer(layers, 9, "Z"))
    }

    @Test fun rotateNinetySnapsAndWraps() {
        assertEquals(90f, rotateLayer90(layer(1)).rotation, 1e-4f)
        assertEquals(180f, rotateLayer90(layer(1).copy(rotation = 90f)).rotation, 1e-4f)
        assertEquals(-90f, rotateLayer90(layer(1).copy(rotation = 180f)).rotation, 1e-4f)
        assertEquals(-90f, rotateLayer90(layer(1), clockwise = false).rotation, 1e-4f)
    }

    @Test fun alignPutsLayersOnEdgesAndCentre() {
        val l = layer(1, x = .4f, y = .4f, w = .2f, h = .1f)
        assertEquals(0f, alignLayer(l, Align.Left).x, 1e-6f)
        assertEquals((1f - l.width) / 2f, alignLayer(l, Align.CenterH).x, 1e-6f)
        assertEquals(1f - l.width, alignLayer(l, Align.Right).x, 1e-6f)
        assertEquals(0f, alignLayer(l, Align.Top).y, 1e-6f)
        assertEquals((1f - l.height) / 2f, alignLayer(l, Align.CenterV).y, 1e-6f)
        assertEquals(1f - l.height, alignLayer(l, Align.Bottom).y, 1e-6f)
        val c = centerLayer(l)
        assertEquals((1f - l.width) / 2f, c.x, 1e-6f)
        assertEquals((1f - l.height) / 2f, c.y, 1e-6f)
    }

    @Test fun nudgeStaysInsideTheCanvas() {
        val l = layer(1, x = .95f, y = .1f, w = .3f)
        assertEquals(1f - l.width, nudgeLayer(l, .5f, 0f).x, 1e-6f)
        assertEquals(0f, nudgeLayer(l, 0f, -5f).y, 1e-6f)
    }

    @Test fun resetTransformRestoresKindDefaults() {
        val messy = layer(1, kind = "camera", x = .5f, y = .5f, w = .6f, h = .6f).copy(rotation = 45f, opacity = .2f, cropLeft = .3f)
        val reset = resetTransform(messy)
        assertEquals(.08f, reset.x, 1e-6f)
        assertEquals(.30f, reset.width, 1e-6f)
        assertEquals(.24f, reset.height, 1e-6f)
        assertEquals(0f, reset.rotation, 1e-6f)
        assertEquals(1f, reset.opacity, 1e-6f)
        assertEquals(0f, reset.cropLeft, 1e-6f)
    }

    @Test fun hitTestPicksTopmostVisibleUnlockedLayer() {
        val layers = listOf(
            layer(1, x = 0f, y = 0f, w = 1f, h = 1f),
            layer(2, x = .2f, y = .2f, w = .4f, h = .4f),
            layer(3, x = .2f, y = .2f, w = .4f, h = .4f).copy(locked = true),
            layer(4, x = .2f, y = .2f, w = .4f, h = .4f).copy(visible = false)
        )
        assertEquals(2L, hitTest(layers, .3f, .3f)?.id)
        assertEquals(1L, hitTest(layers, .9f, .9f)?.id)
        assertNull(hitTest(emptyList(), .5f, .5f))
    }

    // ---- snapping --------------------------------------------------------------------------

    @Test fun snapMoveSticksToCanvasCentre() {
        val result = snapMove(.395f, .1f, .2f, .2f, emptyList())
        assertEquals(.4f, result.x, 1e-4f)
        assertEquals(.5f, result.guideX!!, 1e-6f)
        assertNull(result.guideY)
        assertEquals(.1f, result.y, 1e-6f)
    }

    @Test fun snapMoveSticksToOtherLayerEdges() {
        val other = layer(2, x = .41f, y = .7f, w = .2f, h = .1f)
        val result = snapMove(.2f, .05f, .2f, .2f, listOf(other))
        assertEquals(.21f, result.x, 1e-4f)
        assertEquals(.41f, result.guideX!!, 1e-6f)
        assertNull(result.guideY)
    }

    @Test fun snapMoveLeavesFarAwayBoxesAlone() {
        val result = snapMove(.13f, .22f, .1f, .1f, emptyList())
        assertEquals(.13f, result.x, 1e-6f)
        assertEquals(.22f, result.y, 1e-6f)
        assertNull(result.guideX)
        assertNull(result.guideY)
    }

    @Test fun snapValueFindsNearestTarget() {
        val targets = listOf(0f, .5f, 1f)
        assertEquals(.5f, snapValue(.503f, targets), 1e-6f)
        assertEquals(.6f, snapValue(.6f, targets), 1e-6f)
    }

    // ---- transitions -----------------------------------------------------------------------

    @Test fun transitionProgressIsSmoothAndBounded() {
        assertEquals(0f, transitionProgress(0, 300), 1e-6f)
        assertEquals(.5f, transitionProgress(150, 300), 1e-6f)
        assertEquals(1f, transitionProgress(300, 300), 1e-6f)
        assertEquals(1f, transitionProgress(999, 300), 1e-6f)
        assertEquals(1f, transitionProgress(0, 0), 1e-6f)
    }

    @Test fun transitionSettingsAreNormalised() {
        assertEquals(SceneTransition(TRANSITION_FADE, 100), normalizeTransition("bogus", 50))
        assertEquals(SceneTransition(TRANSITION_SLIDE, 2000), normalizeTransition("slide", 5000))
        assertEquals(0, SceneTransition(TRANSITION_CUT, 300).effectiveMs)
        assertEquals(300, SceneTransition(TRANSITION_FADE, 300).effectiveMs)
    }

    // ---- templates -------------------------------------------------------------------------

    @Test fun everyTemplateBuildsAValidScene() {
        SceneTemplate.values().forEach { template ->
            val built = buildTemplate(template, emptyList(), sequentialIds(1000))
            assertEquals(template.label, built.name)
            assertTrue(built.layers.isNotEmpty())
            assertEquals(built.layers.size, built.layers.map { it.id }.toSet().size)
            assertTrue(built.layers.all { it.id != 0L })
        }
    }

    @Test fun templateNamesAndIdsDoNotCollideWithExistingScenes() {
        val existing = listOf(scene(1000, "Gameplay + facecam"))
        val built = buildTemplate(SceneTemplate.GameplayFacecam, existing, sequentialIds(1000))
        assertEquals("Gameplay + facecam 2", built.name)
        assertNotEquals(1000L, built.id)
    }

    // ---- undo / redo -----------------------------------------------------------------------

    @Test fun undoRedoRoundTrip() {
        val stack = UndoStack<Int>(10)
        assertFalse(stack.canUndo())
        stack.commit(1, 2)
        stack.commit(2, 3)
        assertTrue(stack.canUndo())
        assertEquals(2, stack.undo(3))
        assertTrue(stack.canRedo())
        assertEquals(3, stack.redo(2))
        assertEquals(2, stack.undoSize)
        assertNull(UndoStack<Int>().undo(1))
        assertNull(UndoStack<Int>().redo(1))
    }

    @Test fun undoStackIsBoundedAndIgnoresNoOps() {
        val stack = UndoStack<Int>(3)
        stack.commit(5, 5)
        assertFalse(stack.canUndo())
        for (i in 0 until 5) stack.commit(i, i + 1)
        assertEquals(3, stack.undoSize)
        assertEquals(4, stack.undo(5))
        assertEquals(3, stack.undo(4))
        assertEquals(2, stack.undo(3))
        assertNull(stack.undo(2))
    }

    @Test fun newEditClearsTheRedoBranch() {
        val stack = UndoStack<Int>(10)
        stack.commit(1, 2)
        stack.undo(2)
        assertTrue(stack.canRedo())
        stack.commit(1, 9)
        assertFalse(stack.canRedo())
    }
}
