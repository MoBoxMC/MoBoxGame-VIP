package org.moboxmc.MoBoxGame.VIP.Config;

import org.junit.Test;
import org.moboxmc.MoBoxGame.Lib.Config.MapConfig;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VipLevelCatalogTest {
    @Test
    public void parsesBundledLevelFile() {
        InputStream input = getClass().getClassLoader().getResourceAsStream("moboxgame/vip/vip.yml");
        assertNotNull(input);
        Map<?,?> raw = (Map<?,?>) new Yaml(new SafeConstructor()).load(input);
        VipLevelCatalog catalog = VipLevelCatalog.fromConfig(new MapConfig(toStringMap(raw)));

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

    private Map<String,Object> toStringMap(Map<?,?> source) {
        Map<String,Object> result = new LinkedHashMap<String,Object>();
        for (Map.Entry<?,?> entry : source.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Map) {
                value = toStringMap((Map<?,?>) value);
            }
            result.put(String.valueOf(entry.getKey()),value);
        }
        return result;
    }
}