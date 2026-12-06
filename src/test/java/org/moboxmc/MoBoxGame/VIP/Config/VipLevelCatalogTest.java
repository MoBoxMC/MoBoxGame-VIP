package org.moboxmc.MoBoxGame.VIP.Config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfig;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VipLevelCatalogTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void parsesBundledLevelFile() throws Exception {
        Path configPath = temporaryFolder.newFile("vip.yml").toPath();
        InputStream input = getClass().getClassLoader().getResourceAsStream("moboxgame/vip/vip.yml");
        assertNotNull(input);
        try {
            Files.copy(input,configPath,StandardCopyOption.REPLACE_EXISTING);
        } finally {
            input.close();
        }
        VipLevelCatalog catalog = VipLevelCatalog.fromConfig(new YamlConfig(configPath));

        assertEquals(3,catalog.getLevels().size());
        assertTrue(catalog.getManagedGroups().contains("vip_bronze"));
        VipLevel bronze = catalog.get(1);
        assertNotNull(bronze);
        assertEquals("bronze",bronze.getKey());
        assertEquals("vip_bronze",bronze.getGroup());
        assertEquals(1.10D,bronze.getMultiplier(),0.0001D);
        assertEquals(1,bronze.getDailyRewardCommands().size());
        assertTrue(catalog.get(3).isJoinFull());
    }
}