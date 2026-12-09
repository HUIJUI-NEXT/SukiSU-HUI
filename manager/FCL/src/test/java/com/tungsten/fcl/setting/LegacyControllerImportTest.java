package com.tungsten.fcl.setting;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;

public class LegacyControllerImportTest {
    @Test
    public void changedOrDuplicateControllerIdCannotPublishUnderAnotherId() throws Exception {
        Path source = Files.createTempFile("changed-controller-", ".json");
        Path copy = Files.createTempFile("pending-controller-", ".json");
        try {
            Files.write(source, "{\"id\":\"expected\",\"id\":\"../outside\"}".getBytes(StandardCharsets.UTF_8));
            Method write = Controllers.class.getDeclaredMethod("writeImportedController", Path.class, Path.class, String.class, JsonArray.class, JsonArray.class);
            write.setAccessible(true);
            try {
                write.invoke(null, source, copy, "expected", new JsonArray(), new JsonArray());
                fail("Changed controller ID must be rejected");
            } catch (java.lang.reflect.InvocationTargetException expected) {
                assertTrue(expected.getCause() instanceof java.io.IOException);
            }
            assertEquals(0, Files.size(copy));
        } finally {
            Files.deleteIfExists(source);
            Files.deleteIfExists(copy);
        }
    }

    @Test
    public void copiedLegacyStylesCannotReplaceCurrentProductStyleNames() throws Exception {
        Path source = Files.createTempFile("old-controller-", ".json");
        Path copy = Files.createTempFile("new-controller-", ".json");
        String original = "{\"id\":\"old-uuid\",\"buttonStyles\":[{\"name\":\"shared\",\"textColor\":123}],\"viewGroups\":[{\"viewData\":{\"buttonList\":[{\"style\":\"shared\",\"text\":\"keep me\"}],\"directionList\":[{\"style\":{\"name\":\"inline\",\"width\":90}}]}}]}";
        try {
            Files.write(source, original.getBytes(StandardCharsets.UTF_8));
            JsonArray buttons = JsonParser.parseString("[{\"name\":\"shared\",\"textColor\":999},{\"name\":\"global-only\"}]").getAsJsonArray();
            JsonArray directions = JsonParser.parseString("[{\"name\":\"inline\"}]").getAsJsonArray();
            Method write = Controllers.class.getDeclaredMethod("writeImportedController", Path.class, Path.class, String.class, JsonArray.class, JsonArray.class);
            write.setAccessible(true);
            write.invoke(null, source, copy, "old-uuid", buttons, directions);
            JsonObject result = JsonParser.parseString(new String(Files.readAllBytes(copy), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("old-uuid", result.get("id").getAsString());
            assertEquals("Legacy / old-uuid / shared", result.getAsJsonArray("buttonStyles").get(0).getAsJsonObject().get("name").getAsString());
            assertEquals(123, result.getAsJsonArray("buttonStyles").get(0).getAsJsonObject().get("textColor").getAsInt());
            assertEquals("Legacy / old-uuid / global-only", result.getAsJsonArray("buttonStyles").get(1).getAsJsonObject().get("name").getAsString());
            JsonObject data = result.getAsJsonArray("viewGroups").get(0).getAsJsonObject().getAsJsonObject("viewData");
            assertEquals("Legacy / old-uuid / shared", data.getAsJsonArray("buttonList").get(0).getAsJsonObject().get("style").getAsString());
            assertEquals("keep me", data.getAsJsonArray("buttonList").get(0).getAsJsonObject().get("text").getAsString());
            assertEquals("Legacy / old-uuid / inline", data.getAsJsonArray("directionList").get(0).getAsJsonObject().getAsJsonObject("style").get("name").getAsString());
            assertEquals("shared", buttons.get(0).getAsJsonObject().get("name").getAsString());
            assertEquals(original, new String(Files.readAllBytes(source), StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(source);
            Files.deleteIfExists(copy);
        }
    }
}
