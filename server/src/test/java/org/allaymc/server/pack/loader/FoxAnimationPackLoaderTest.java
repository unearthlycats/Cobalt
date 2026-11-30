package org.allaymc.server.pack.loader;

import com.google.gson.JsonParser;
import org.allaymc.api.pack.Pack;
import org.allaymc.api.pack.PackManifest;
import org.allaymc.server.ServerSettings;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code FoxAnimationPackLoaderTest} verifies the bundled Fox animation pack's identity and client payload.
 * The checks protect required asset availability, cache-invalidating pack identity, the stock Fox animation aliases,
 * the absence of setup body-position animation, preserved horizontal preparation wiggle, and the physics-driven bone
 * set used by Bedrock clients. It also verifies that airborne animation begins only after upward motion starts.
 */
class FoxAnimationPackLoaderTest {

    /**
     * The bundled archive must retain Fox animation aliases consumed by the stock client controller.
     * Its setup pose must not animate vertical body position, while its interested pose preserves the horizontal
     * wiggle and head transforms target the geometry's existing head bone. The controller must not enter pounce
     * from a transient grounded-state change without actual upward motion.
     */
    @Test
    void loaderPackagesRequiredPackAndPhysicsBoundAnimation() throws Exception {
        var loader = new FoxAnimationPackLoader();
        var manifest = PackManifest.load(loader);

        assertNotNull(manifest);
        assertTrue(manifest.isValid());
        assertEquals(Pack.Type.RESOURCES, manifest.getModules().getFirst().getType());
        assertEquals("1.0.6", manifest.getHeader().getVersion().getVersion());

        var archive = loader.readAllBytes();
        assertArrayEquals(archive, new FoxAnimationPackLoader().readAllBytes());
        var files = new HashMap<String, byte[]>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                files.put(entry.getName(), zip.readAllBytes());
            }
        }

        assertTrue(files.containsKey("manifest.json"));
        assertTrue(files.containsKey("animations/fox_pounce.animation.json"));
        assertTrue(files.containsKey("animation_controllers/fox.animation_controllers.json"));
        assertFalse(files.containsKey("animations/fox.animation.json"));
        var animations = JsonParser.parseString(
                new String(files.get("animations/fox_pounce.animation.json"), StandardCharsets.UTF_8)
        ).getAsJsonObject().getAsJsonObject("animations");
        assertTrue(animations.keySet().containsAll(List.of(
                "animation.fox.setup",
                "animation.fox.crouch",
                "animation.fox.wiggle",
                "animation.fox.pounce"
        )));
        var controllers = JsonParser.parseString(
                new String(files.get("animation_controllers/fox.animation_controllers.json"), StandardCharsets.UTF_8)
        ).getAsJsonObject().getAsJsonObject("animation_controllers");
        var foxController = controllers.getAsJsonObject("controller.animation.fox.move");
        var wiggleTransitions = foxController.getAsJsonObject("states")
                .getAsJsonObject("wiggle").getAsJsonArray("transitions");
        var pounceTransition = wiggleTransitions.get(2).getAsJsonObject();
        assertTrue(pounceTransition.has("pounce"));
        assertEquals(
                "!query.is_on_ground && query.vertical_speed > 0.1",
                pounceTransition.get("pounce").getAsString()
        );

        var setupBody = animations.getAsJsonObject("animation.fox.setup")
                .getAsJsonObject("bones").getAsJsonObject("body");
        assertFalse(setupBody.has("position"), "setup must not animate body position vertically");

        var pounceBones = animations.getAsJsonObject("animation.fox.pounce")
                .getAsJsonObject("bones");
        assertTrue(pounceBones.keySet().containsAll(List.of(
                "body", "head", "tail", "leg0", "leg1", "leg2", "leg3"
        )));
        for (var bone : List.of("body", "head", "tail", "leg0", "leg1", "leg2", "leg3")) {
            assertTrue(pounceBones.getAsJsonObject(bone).get("rotation").toString()
                    .contains("query.vertical_speed"), bone + " must follow airborne vertical speed");
        }
        assertEquals(
                -1.4,
                pounceBones.getAsJsonObject("body").getAsJsonArray("position").get(1).getAsDouble(),
                0.0
        );
        var bodyPitch = pounceBones.getAsJsonObject("body").getAsJsonArray("rotation").get(0).getAsString();
        var headPitch = pounceBones.getAsJsonObject("head").getAsJsonArray("rotation").get(0).getAsString();
        assertTrue(bodyPitch.contains("* -2.0"), "Body pitch must stay subtle as physics speed changes");
        assertTrue(headPitch.contains("* 18.0"), "Head pitch must counter-tilt independently from the body");
        assertNotEquals(bodyPitch, headPitch, "Body and head must not share one identical pitch transform");

        var crouchBones = animations.getAsJsonObject("animation.fox.crouch").getAsJsonObject("bones");
        assertTrue(crouchBones.getAsJsonObject("body").has("position"));
        assertTrue(crouchBones.getAsJsonObject("head").has("position"));
        assertTrue(crouchBones.getAsJsonObject("tail").has("rotation"));
        var crouchHeadRoll = crouchBones.getAsJsonObject("head").getAsJsonArray("rotation").get(2).getAsString();
        assertEquals("0.0", crouchHeadRoll);
        assertFalse(crouchBones.getAsJsonObject("body").getAsJsonArray("position").get(1).toString()
                .contains("math.sin"));
        assertEquals(
                crouchBones.getAsJsonObject("body").getAsJsonArray("position"),
                pounceBones.getAsJsonObject("body").getAsJsonArray("position")
        );

        var wiggleBones = animations.getAsJsonObject("animation.fox.wiggle").getAsJsonObject("bones");
        assertTrue(wiggleBones.keySet().containsAll(List.of(
                "body", "head", "tail", "leg0", "leg1", "leg2", "leg3"
        )));
        var wiggleBody = wiggleBones.getAsJsonObject("body");
        assertTrue(wiggleBody.has("rotation"));
        var wiggleBodyRotation = wiggleBody.getAsJsonArray("rotation");
        assertEquals("0.0", wiggleBodyRotation.get(0).toString());
        assertEquals(
                "math.cos(query.life_time * 20.0 * 53.7) * 5.0 - this",
                wiggleBodyRotation.get(1).getAsString()
        );
        assertEquals("0.0", wiggleBodyRotation.get(2).toString());
        assertFalse(wiggleBody.getAsJsonArray("position").get(1).toString()
                .contains("math.sin"));
        assertEquals(
                crouchBones.getAsJsonObject("body").getAsJsonArray("position"),
                wiggleBones.getAsJsonObject("body").getAsJsonArray("position")
        );
        assertFalse(wiggleBones.getAsJsonObject("tail").getAsJsonArray("rotation").toString().contains("53.7"));
        var wiggleHeadRoll = wiggleBones.getAsJsonObject("head").getAsJsonArray("rotation").get(2).getAsString();
        assertTrue(wiggleHeadRoll.contains("query.anim_time"));

        var pounceHeadRoll = pounceBones.getAsJsonObject("head").getAsJsonArray("rotation").get(2).getAsString();
        assertTrue(pounceHeadRoll.contains("query.target_y_rotation"));
    }

    /**
     * The server must advertise mandatory pack acceptance by default because clients need the bundled bone animation.
     * An explicit server configuration may still change this global resource-pack policy.
     */
    @Test
    void resourcePackAcceptanceIsRequiredByDefault() {
        assertTrue(new ServerSettings.ResourcePackSettings().forceResourcePacks());
    }
}
