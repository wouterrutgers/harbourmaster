package com.harbourmaster.data;

import java.util.Set;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.gameval.ItemID;

public final class CargoHoldItems {
    private static final int COURIER_CRATE_PARAM = 2504;
    private static final int BOUNTY_ITEM_PARAM = 2505;
    private static final Set<Integer> SALVAGE_AND_FISH = Set.of(
            ItemID.SAILING_SMALL_SHIPWRECK_SALVAGE,
            ItemID.SAILING_FISHERMAN_SHIPWRECK_SALVAGE,
            ItemID.SAILING_BARRACUDA_SHIPWRECK_SALVAGE,
            ItemID.SAILING_LARGE_SHIPWRECK_SALVAGE,
            ItemID.SAILING_PIRATE_SHIPWRECK_SALVAGE,
            ItemID.SAILING_MERCENARY_SHIPWRECK_SALVAGE,
            ItemID.SAILING_FREMENNIK_SHIPWRECK_SALVAGE,
            ItemID.SAILING_MERCHANT_SHIPWRECK_SALVAGE,
            ItemID.RAW_GIANT_KRILL,
            ItemID.POH_TROPHYDROP_GIANT_KRILL,
            ItemID.FISH_CRATE_GIANT_KRILL,
            ItemID.FISH_CRATE_GIANT_KRILL_VAR,
            ItemID.RAW_HADDOCK,
            ItemID.POH_TROPHYDROP_HADDOCK,
            ItemID.FISH_CRATE_HADDOCK,
            ItemID.FISH_CRATE_HADDOCK_VAR,
            ItemID.RAW_YELLOWFIN,
            ItemID.POH_TROPHYDROP_YELLOWFIN,
            ItemID.FISH_CRATE_YELLOWFIN,
            ItemID.FISH_CRATE_YELLOWFIN_VAR,
            ItemID.RAW_HALIBUT,
            ItemID.POH_TROPHYDROP_HALIBUT,
            ItemID.FISH_CRATE_HALIBUT,
            ItemID.FISH_CRATE_HALIBUT_VAR,
            ItemID.RAW_BLUEFIN,
            ItemID.POH_TROPHYDROP_BLUEFIN,
            ItemID.FISH_CRATE_BLUEFIN,
            ItemID.FISH_CRATE_BLUEFIN_VAR,
            ItemID.RAW_MARLIN,
            ItemID.POH_TROPHYDROP_MARLIN,
            ItemID.FISH_CRATE_MARLIN,
            ItemID.FISH_CRATE_MARLIN_VAR,
            ItemID.TBWT_RAW_KARAMBWANJI,
            ItemID.RAW_SHRIMP,
            ItemID.SHRIMP,
            ItemID.RAW_ANCHOVIES,
            ItemID.ANCHOVIES,
            ItemID.RAW_SARDINE,
            ItemID.SARDINE,
            ItemID.RAW_HERRING,
            ItemID.HERRING,
            ItemID.RAW_MACKEREL,
            ItemID.MACKEREL,
            ItemID.RAW_COD,
            ItemID.COD,
            ItemID.RAW_BASS,
            ItemID.BASS,
            ItemID.RAW_TUNA,
            ItemID.TUNA,
            ItemID.RAW_SWORDFISH,
            ItemID.SWORDFISH,
            ItemID.RAW_LOBSTER,
            ItemID.LOBSTER,
            ItemID.RAW_ANGLERFISH,
            ItemID.ANGLERFISH,
            ItemID.RAW_MONKFISH,
            ItemID.MONKFISH,
            ItemID.RAW_SHARK,
            ItemID.SHARK,
            ItemID.TBWT_RAW_KARAMBWAN,
            ItemID.TBWT_COOKED_KARAMBWAN);

    private CargoHoldItems() {}

    public static boolean lostOnSummon(Client client, Item item) {
        if (item.getId() <= 0 || item.getQuantity() <= 0) {
            return false;
        }
        if (SALVAGE_AND_FISH.contains(item.getId())) {
            return true;
        }
        ItemComposition definition = client.getItemDefinition(item.getId());
        return definition.getIntValue(COURIER_CRATE_PARAM) == 1 || definition.getIntValue(BOUNTY_ITEM_PARAM) == 1;
    }
}
