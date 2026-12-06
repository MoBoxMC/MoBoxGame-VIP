package org.moboxmc.MoBoxGame.VIP.Config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfig;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VipConfigMigrationTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void migratesLegacyKeysAndPreservesUnknownKeys() throws Exception {
        Path file = temporaryFolder.newFile("config.yml").toPath();
        Files.write(file,Arrays.asList(
                "#保留注释",
                "configVersion: 1",
                "serverId: \"vip-test\"",
                "dailyReward:",
                "  timeZone: \"Asia/Shanghai\"",
                "  resetHour: 4",
                "permissions:",
                "  joinFull: \"moboxgame.vip.joinfull\"",
                "  admin: \"moboxgame.admin.vip\"",
                "unknownCustomKey: \"keep\""
        ),StandardCharsets.UTF_8);

        assertTrue(VipConfigMigration.migrate(file));

        String migrated = new String(Files.readAllBytes(file),StandardCharsets.UTF_8);
        assertTrue(migrated.contains("config-version: 2"));
        assertTrue(migrated.contains("server-id: \"vip-test\""));
        assertTrue(migrated.contains("daily-reward:"));
        assertTrue(migrated.contains("  time-zone: \"Asia/Shanghai\""));
        assertTrue(migrated.contains("  reset-hour: 4"));
        assertTrue(migrated.contains("  join-full: \"moboxgame.vip.joinfull\""));
        assertTrue(migrated.contains("  admin: \"moboxgame.vip.admin\""));
        assertTrue(migrated.contains("unknownCustomKey: \"keep\""));

        YamlConfig config = new YamlConfig(file,new Yaml(new SafeConstructor()));
        VipConfigMigration.requireCurrent(config,"config.yml");
        assertEquals(2,config.getInt("config-version",-1));
    }
}