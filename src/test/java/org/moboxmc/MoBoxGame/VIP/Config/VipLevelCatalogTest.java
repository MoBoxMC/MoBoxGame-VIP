package org.moboxmc.MoBoxGame.VIP.Config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfig;
import org.moboxmc.MoBoxGame.VIP.API.VipApi;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class VipLevelCatalogTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void parsesBundledSixLevelFile() throws Exception {
        VipLevelCatalog catalog = loadBundledCatalog();

        assertEquals(VipApi.DEFAULT_LEVEL_COUNT,catalog.getLevels().size());
        assertEquals(6,catalog.getMaxLevel());
        assertLevel(catalog,1,"vip","&9VIP","vip");
        assertLevel(catalog,2,"vip_plus","&eVIP+","vip_plus");
        assertLevel(catalog,3,"svip","&6SVIP","svip");
        assertLevel(catalog,4,"svip_plus","&bSVIP+","svip_plus");
        assertLevel(catalog,5,"mvp","&eMVP","mvp");
        assertLevel(catalog,6,"mvp_plus","&6MVP+","mvp_plus");
        assertTrue(catalog.getManagedGroups().contains("vip"));
        assertTrue(catalog.getManagedGroups().contains("mvp_plus"));
    }

    @Test
    public void defaultTierFeaturesRemainDisabled() throws Exception {
        VipLevelCatalog catalog = loadBundledCatalog();

        for (VipLevel level : catalog.asList()) {
            assertEquals(1.0D,level.getMultiplier(),0.0001D);
            assertEquals(0,level.getQueuePriority());
            assertFalse(level.isJoinFull());
            assertFalse(level.hasDailyReward());
        }
    }

    @Test
    public void legacyThreeLevelCatalogStillLoads() throws Exception {
        Path file = temporaryFolder.newFile("legacy-vip.yml").toPath();
        Files.write(file,Arrays.asList(
                "config-version: 2",
                "levels:",
                "  1:",
                "    key: \"bronze\"",
                "    group: \"vip_bronze\"",
                "  2:",
                "    key: \"silver\"",
                "    group: \"vip_silver\"",
                "  3:",
                "    key: \"gold\"",
                "    group: \"vip_gold\""
        ),StandardCharsets.UTF_8);

        VipLevelCatalog catalog = VipLevelCatalog.fromConfig(new YamlConfig(file));

        assertEquals(3,catalog.getLevels().size());
        assertEquals(3,catalog.getMaxLevel());
        assertNotNull(catalog.get(1));
        assertNotNull(catalog.get(2));
        assertNotNull(catalog.get(3));
        assertNull(catalog.get(4));
    }

    @Test
    public void parserDefaultsNewTierFeaturesOff() throws Exception {
        Path file = temporaryFolder.newFile("custom-vip.yml").toPath();
        Files.write(file,Arrays.asList(
                "config-version: 2",
                "levels:",
                "  4:",
                "    key: \"svip_plus\"",
                "    group: \"svip_plus\""
        ),StandardCharsets.UTF_8);

        VipLevel level = VipLevelCatalog.fromConfig(new YamlConfig(file)).get(4);

        assertNotNull(level);
        assertEquals(1.0D,level.getMultiplier(),0.0001D);
        assertEquals(0,level.getQueuePriority());
        assertFalse(level.isJoinFull());
        assertFalse(level.hasDailyReward());
    }

    private VipLevelCatalog loadBundledCatalog() throws Exception {
        Path configPath = temporaryFolder.newFile("vip.yml").toPath();
        InputStream input = getClass().getClassLoader().getResourceAsStream("moboxgame/vip/vip.yml");
        assertNotNull(input);
        try {
            Files.copy(input,configPath,StandardCopyOption.REPLACE_EXISTING);
        } finally {
            input.close();
        }
        return VipLevelCatalog.fromConfig(new YamlConfig(configPath));
    }

    private void assertLevel(VipLevelCatalog catalog, int levelNumber, String key,
                             String displayName, String group) {
        VipLevel level = catalog.get(levelNumber);
        assertNotNull(level);
        assertEquals(key,level.getKey());
        assertEquals(displayName,level.getDisplayName());
        assertEquals(group,level.getGroup());
    }
}
