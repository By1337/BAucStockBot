package dev.by1337.stock;

import dev.by1337.auc.search.filter.SearchFilter;
import dev.by1337.auc.search.filter.SearchFilterParser;
import dev.by1337.auc.util.number.EconomyUtil;
import dev.by1337.yaml.BukkitCodecs;
import dev.by1337.yaml.decoder.InlineYamlDecoder;
import dev.by1337.yaml.decoder.RecordYamlDecoder;
import dev.by1337.yaml.decoder.YamlDecoder;
import it.unimi.dsi.fastutil.doubles.Double2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import org.bukkit.Material;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

public class Config {
    public static final YamlDecoder<Config> DECODER = RecordYamlDecoder.mapOf(
            Config::new,
            Bot.DECODER.fieldOf("bot"),
            YamlDecoder.mapOf(BukkitCodecs.material().wildcard().asDecoder(), ListPrice.DECODER)
                    .map(m -> Config.unpack(m))
                    .fieldOf("list"),
            YamlDecoder.mapOf(SearchFilterParser.DECODER, YamlDecoder.DOUBLE)
                    .map(m -> new Object2DoubleOpenHashMap<>(m))
                    .fieldOf("instant_buy")
    );
    public final Bot bot;
    public final Map<Material, ListPrice> list;
    public final Object2DoubleOpenHashMap<SearchFilter> instant_buy;

    public Config(Bot bot, Map<Material, ListPrice> list, Object2DoubleOpenHashMap<SearchFilter> instantBuy) {
        this.bot = bot;
        this.list = list;
        instant_buy = instantBuy;
    }


    private static <K, V> Map<K, V> unpack(Map<List<K>, V> map) {
        return unpack(map, (v, v1) -> v);
    }

    private static <K, V> Map<K, V> unpack(Map<List<K>, V> map, BiFunction<V, V, V> remappingFunction) {
        Map<K, V> result = new HashMap<>();
        map.forEach((l, v) -> {
            for (K k : l) {
                result.merge(k, v, remappingFunction);
            }
        });
        return result;
    }

    public record Bot(UUID uuid, String name) {
        public static final YamlDecoder<Bot> DECODER = RecordYamlDecoder.mapOf(
                Bot::new,
                YamlDecoder.STRING.map(UUID::fromString).or(YamlDecoder.STRING.map(s -> UUID.nameUUIDFromBytes(("OfflinePlayer:" + s).getBytes(StandardCharsets.UTF_8))))
                        .fieldOf("uuid"),
                YamlDecoder.STRING.fieldOf("name")
        );
    }

    public record ListPrice(long lprice, int count, int lots) {
        public static final YamlDecoder<ListPrice> DECODER = InlineYamlDecoder.inline(
                ";",
                "<цена за шт>;<количество в лоте>;<количество лотов>",
                ListPrice::new,
                YamlDecoder.DOUBLE.map(EconomyUtil::toCents).fieldOf(),
                YamlDecoder.INT.fieldOf(),
                YamlDecoder.INT.fieldOf()
        );
    }
}
