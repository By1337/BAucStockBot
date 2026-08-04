package dev.by1337.stock;

import dev.by1337.auc.addon.AbstractAddon;
import dev.by1337.auc.addon.BAucAddon;
import dev.by1337.auc.pipeline.LocalPipeline;
import dev.by1337.yaml.YamlMap;

import java.io.File;

@BAucAddon(name = "BAucStockBot")
public class Main extends AbstractAddon {
    private Config config;
    @Override
    protected void onEnable() {
        File cfg = new File(getPlugin().getDataFolder(), "addons_cfg/BAucStockBot/config.yml");
        cfg.getParentFile().mkdirs();
        saveResourceToFile("config.yml", cfg);
        config = Config.DECODER.decode(YamlMap.load(cfg).get()).getOrThrow();
    }

    @Override
    protected void onDisable() {
    }

    @Override
    public void bootAucPipeline(LocalPipeline localPipeline) {
        localPipeline.addLast("bauc-stock-bot", new Bot(config));
    }
}
