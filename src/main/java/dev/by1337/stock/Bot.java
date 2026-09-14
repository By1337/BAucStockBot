package dev.by1337.stock;

import dev.by1337.auc.auc.ClientAucLot;
import dev.by1337.auc.common.network.s2c.S2CEndOfLots;
import dev.by1337.auc.handler.Auction;
import dev.by1337.auc.handler.SimpleAuction;
import dev.by1337.auc.handler.event.LotUpdateEvent;
import dev.by1337.auc.handler.event.RemoveLotEvent;
import dev.by1337.auc.pipeline.LocalChannelContext;
import dev.by1337.auc.pipeline.LocalChannelHandler;
import dev.by1337.auc.pipeline.LocalPipeline;
import dev.by1337.auc.pipeline.Remote;
import dev.by1337.auc.search.filter.EmptySearchFilter;
import dev.by1337.auc.search.filter.SearchFilter;
import dev.by1337.auc.transaction.AddLotTransaction;
import dev.by1337.auc.transaction.BuyLotTransaction;
import dev.by1337.auc.util.number.EconomyUtil;
import dev.by1337.sync.common.channel.ChannelMessage;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class Bot implements LocalChannelHandler {
    private static final BuyFilter EMPTY = new BuyFilter(0, EmptySearchFilter.INSTANCE, 0);
    private final Config config;
    private final Int2ObjectOpenHashMap<List<BuyFilter>> instant_buy_filters = new Int2ObjectOpenHashMap<>();
    private Auction auction;
    private final BitSet visitedFilters;
    private final Int2ObjectOpenHashMap<BuyFilter> instant_buy_cache = new Int2ObjectOpenHashMap<>(100_000);
    private final MaterialMap<BotListData> material2list_data;
    private final List<BotListData> list_data;
    private boolean aucLoaded;
    private final Int2ObjectOpenHashMap<ClientAucLot> botOwnedLots = new Int2ObjectOpenHashMap<>();

    public Bot(Config config) {
        this.config = config;
        AtomicInteger counter = new AtomicInteger();
        config.instant_buy.object2DoubleEntrySet().forEach((entry) -> {
            var filter = entry.getKey();
            long cents = EconomyUtil.toCents(entry.getDoubleValue());
            BuyFilter pair = new BuyFilter(counter.getAndIncrement(), filter, cents);
            filter.forEachAnds(arr -> {
                for (int i : arr) {
                    var list = instant_buy_filters.computeIfAbsent(i, k -> new ArrayList<>());
                    if (!list.contains(pair)) {
                        list.add(pair);
                    }
                }
            });
        });
        visitedFilters = new BitSet(counter.get());
        material2list_data = new MaterialMap<>();
        list_data = new ArrayList<>();
        config.list.forEach((k, v) -> {
            var data = new BotListData(v, k);
            material2list_data.put(k, data);
            list_data.add(data);
        });

    }

    @Override
    public void init(LocalPipeline pipeline, Remote remote, SimpleAuction auc) {
        auction = auc.auction();
        auction.setName(config.bot.uuid(), config.bot.name());
    }

    @Override
    public void handle(LocalChannelContext ctx, ChannelMessage msg) throws Exception {
        if (msg instanceof LotUpdateEvent(ClientAucLot lot)) {
            if (lot.owner().equals(config.bot.uuid())) {
                var old = botOwnedLots.put(lot.uid(), lot);
                var data = material2list_data.get(lot.itemStack.material());
                if (data != null) {
                    data.itemsCount += lot.count();
                    if (old != null) {
                        data.itemsCount -= old.count();
                        if (aucLoaded) tryAddLot(data);
                    }
                }
            } else {
                var best = findBestFilter(lot);
                if (best != null && best.centsForOne >= lot.pricer.centsPriceForOne) {
                    new BuyLotTransaction(config.bot.uuid(), lot, lot.count())
                            .noGiveItem()
                            .infinityBalance()
                            .apply(auction);
                }
            }
        } else if (msg instanceof S2CEndOfLots) {
            aucLoaded = true;
            fillAuction();
        } else if (msg instanceof RemoveLotEvent(ClientAucLot lot)) {
            var old = botOwnedLots.remove(lot.uid());
            if (old != null) {
                var data = material2list_data.get(old.itemStack.material());
                if (data != null) {
                    data.itemsCount -= old.count();
                    if (aucLoaded) tryAddLot(data);
                }
            }
        }

        ctx.fire(msg);
    }

    private void fillAuction() {
        for (BotListData data : list_data) {
            tryAddLot(data);
        }
    }

    private void tryAddLot(BotListData data) {
        if (data.inWork) return;
        int miss = Math.min(data.targetCount - data.itemsCount, data.list.count());
        if (miss < data.list.count()) return;
        data.inWork = true;
        new AddLotTransaction(data.getItemStack(), config.bot.uuid(), data.list.lprice() * miss, miss)
                .skipPriceChecks()
                .skipSlotsCheck()
                .apply(auction)
                .then(v -> {
                    data.inWork = false;
                    tryAddLot(data);
                })
        ;
    }

    private @Nullable BuyFilter findBestFilter(ClientAucLot lot) {
        var cache = instant_buy_cache.get(lot.itemStack.id());
        if (cache != null) return cache == EMPTY ? null : cache;

        @Nullable BuyFilter best = null;
        for (int tag : lot.itemStack.tags()) {
            var list = instant_buy_filters.get(tag);
            if (list == null) continue;
            for (BuyFilter filter : list) {
                if (visitedFilters.get(filter.id)) continue;
                visitedFilters.set(filter.id);
                if (best != null && best.centsForOne >= filter.centsForOne) continue;
                if (!filter.filter.matches(lot.itemStack)) continue;
                best = filter;
            }
        }
        visitedFilters.clear();
        instant_buy_cache.put(lot.itemStack.id(), best == null ? EMPTY : best);
        return best;
    }

    @Override
    public void close() {

    }

    private record BuyFilter(int id, SearchFilter filter, long centsForOne) {
    }

    private static class BotListData {
        private final Config.ListPrice list;
        private final Material material;
        private final int targetCount;
        private int itemsCount;
        private @Nullable ItemStack itemStack;
        private boolean inWork;

        public BotListData(Config.ListPrice list, Material material) {
            this.list = list;
            this.material = material;
            targetCount = list.count() * list.lots();
        }

        public ItemStack getItemStack() {
            if (itemStack == null) return itemStack = new ItemStack(material);
            return itemStack;
        }
    }

    private static class MaterialMap<T> {
        private static final Material[] VALUES = Material.values();
        private final Object[] array = new Object[VALUES.length];

        public T put(Material key, T value) {
            int idx = key.ordinal();
            var old = array[idx];
            array[idx] = value;
            return (T) old;
        }

        public T get(Material key) {
            return (T) array[key.ordinal()];
        }
    }
}
