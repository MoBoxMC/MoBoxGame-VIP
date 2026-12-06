package org.moboxmc.MoBoxGame.VIP.Config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.moboxmc.MoBoxGame.Lib.Config.ConfigTemplate;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfig;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfigService;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VipConfigBootstrapTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void releasesAndParsesAllTemplates() throws Exception {
        Path dataDirectory = temporaryFolder.newFolder("MoBoxGame-VIP").toPath();
        YamlConfigService service = new YamlConfigService(dataDirectory,
                "moboxgame/vip/config.yml","moboxgame/vip/messages.yml");
        VipSettings settings = VipSettings.fromConfig(service.getConfig());

        Path vipPath = dataDirectory.resolve(settings.getVipFile());
        Path mysqlPath = dataDirectory.resolve(settings.getMysqlFile());
        assertTrue(ConfigTemplate.copyIfMissing(vipPath,"moboxgame/vip/vip.yml"));
        assertTrue(ConfigTemplate.copyIfMissing(mysqlPath,"moboxgame/vip/mysql.yml"));

        YamlConfig vipConfig = new YamlConfig(vipPath,new Yaml(new SafeConstructor()));
        YamlConfig mysqlConfig = new YamlConfig(mysqlPath,new Yaml(new SafeConstructor()));
        VipLevelCatalog catalog = VipLevelCatalog.fromConfig(vipConfig);
        DatabaseSettings database = DatabaseSettings.fromConfig(mysqlConfig);

        assertEquals("vip-01",service.getConfig().getString("serverId",""));
        assertEquals(3,catalog.getLevels().size());
        assertEquals("moboxgame",database.getDatabase());
        assertEquals("mg_",database.getTablePrefix());
        assertTrue(service.getMessages().contains("vip.status.header"));
    }
}