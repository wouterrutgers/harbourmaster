# Harbourmaster

Harbourmaster is a RuneLite plugin that helps you earn Sailing XP from courier tasks. It recommends offers, guides you through pickups and deliveries, and plots your route between ports.

## How to use

Start at any port with a Sailing noticeboard. You can begin with that board's offers and discover more as you complete deliveries.

1. Enable Harbourmaster in RuneLite. The default settings provide offer recommendations, route guidance and cargo highlights. To include teleports or charter ships, configure the methods you can use under [Settings](#settings).
2. Open the noticeboard and let the route calculation finish. Accept the offers outlined in green, or your configured recommendation colour. Hover a highlighted offer to see the selected jobs in the current plan.
3. Close the board and follow the dock guidance. Use the ledger to collect task crates, then deposit them in your boat's cargo hold. Finish the current port's cargo actions before leaving.
4. Follow the route status to the next port. Sail along the drawn route, or use the teleport or charter instruction when one is recommended.
5. At the destination, take the highlighted delivery crates from the cargo hold, go ashore and use the ledger to deliver them. Cargo labels show where each crate belongs.
6. Check noticeboards when prompted as you reach ports. New offers become part of the plan, so your next destination may change. Accept newly highlighted offers and keep following the dock and travel instructions.

Rewards are normally paid when you finish unloading. If a completed task still occupies a slot afterward, follow the prompt to claim its rewards from the port master.

## How recommendations work

Harbourmaster compares combinations of offers from the boards you have opened, together with your accepted tasks, to find an efficient courier plan. Several tasks sharing a route can be better than one offer with a higher individual XP reward. When new offers appear, Harbourmaster compares courier XP per hour across the whole trip. It includes XP already earned and estimated travel and handling time for both completed and remaining stops. Time spent idle does not count. The next trip starts fresh once you finish the planned deliveries.

Before you open a board, Harbourmaster assumes that deliveries from Prifddinas, Port Roberts and Port Tyras to Lunar Isle and from Aldarin to Prifddinas are available if you meet the requirements. Once you open the board, Harbourmaster uses its actual offers for the rest of the offer cycle.

For example, if you open the Lunar Isle board and later open Deepfin Point's board during the same offer cycle, Harbourmaster remembers both sets of offers. It considers them together when updating the plan and can send you back to Lunar Isle for a useful pickup. You do not need to reopen Lunar Isle's board just to keep those offers in memory.

To leave a courier offer out of the plan, open its context menu and choose **Ignore offer**. Harbourmaster recalculates using your accepted tasks and the remaining offers. Choose **Restore offer** to include it again. Ignored offers become eligible again at the next offer reset.

Harbourmaster uses your hull’s base speed to estimate travel time. It checks the full boat through turns. Actual XP per hour also depends on wind, boosts, walking and cargo handling.

### Offer resets and memory

Remembered offers are cleared after every eight completed port tasks and at the daily reset at 00:00 UTC. After a reset, check boards as you reach ports to discover the new offers and build up a fresh plan.

Logging out or hopping worlds preserves remembered offers when you return to the same account during the same offer cycle. Switching accounts, disabling the plugin or restarting RuneLite clears that memory. Reopen boards afterward to make their offers available to the planner again.

### If no offers are highlighted

Read the message at the bottom of the noticeboard. **Continue to ...** means the plan's next stop is elsewhere. **Close the board and complete the dock actions** means there is cargo or another action to finish here. **No suitable courier offers** means the current information does not provide a suitable courier plan; try another board.

If recommendations are missing, check that:

- **Highlight recommended offers** in **Noticeboard** and **Enable route optimiser** in **Route** are enabled. Both are on by default.
- You have a free task slot. Complete deliveries and claim any outstanding rewards to free occupied slots.
- The route calculation has finished. Highlights are hidden while the planner is updating.

## Soup pet hunting

Choose a **Mode** in the settings. The Soup modes hunt the Sailing pet and are best saved for after 99 Sailing.

- **Courier XP** (default): the most courier XP per hour.
- **Soup: Maximum Efficiency**: Aldarin and Sunset Coast tasks, or Ardougne if you can't use Aldarin. Enable the teleports and boat summoning you have.
- **Soup: Maximum Chill**: Port Sarim and Pandemonium tasks.

Based on echolog's [Soup pet calculations](https://www.reddit.com/r/2007scape/comments/1phlm46/did_some_calculations_on_soup_pet_chance_based_on/).

## Settings

Choose where to show your route: in the game world, on the minimap or on the world map. Enable **Show complete route** to see the rest of your planned journey. Highlight colours, dock guidance and cargo labels can also be adjusted in the plugin settings.

Under **Route**, set **Guidance timeout** to choose how long guidance stays visible when you have no active tasks. The default is 180 seconds (3 minutes) after your last task ends or you close a noticeboard. If you often sail longer to pick up your next task, increase this value.

Enable **Avoid dangerous routes** in **Route** to sail around known aggressive sharks and krakens. Harbourmaster reads your courier boat's fitted keel armour automatically and allows crossings past creatures that cannot damage it.

In **Teleports and charter ships**, enable **Use teleports and charter ships** and select the methods you can use. Each method is disabled by default. Choices include Sailors' amulet destinations, Aldarin and Prifddinas house portals, teleport crystals, Lunar Isle teleports, boat teleports and summons, charter ships, and shipwright recovery. Spells, tablets and capes that reach the same place share one checkbox.

Enabled methods are assumed available whenever the route needs them. The plugin does not check your gear, spellbook, levels, unlocks, charges, runes or coins. Make sure you have the required setup and supplies. Enabling charter ships assumes access to every charter destination. When a route recommends chartering, **Highlight charter crew and map** outlines nearby Trader Crewmembers and the target port on the charter map and destination list. **Swap charter menu option** (disabled by default) promotes a matching `Charter-to <port>` entry (or `Charter`) to left-click on Trader Crewmembers while skipping Shift-click and deprioritised entries.

Harbourmaster detects the teleport focus fitted to each boat automatically. A teleport focus allows summoning; a greater focus also allows teleporting to that boat. Enable the corresponding spell or tablet option in **Teleports and charter ships** as well.

Enable **Shipwright recovery** to pay a shipwright to bring your boat to their port without a teleport focus. [Recovery fees](https://oldschool.runescape.wiki/w/Boat) vary by boat and can be high. The planner compares travel time only and prefers Summon Boat when available.

You can leave a loaded boat docked while collecting known offers at other ports, then return to it. The planner avoids teleports while you or your crew carry crates and avoids summoning or recovering the boat while task cargo is in transit. Harbourmaster does not check the contents of your cargo hold. Check what you could lose before confirming a summon or recovery.

## Screenshots

### Sailing route

![Route guidance drawn over the sea](screenshots/sailing-route.png)

### Dock guidance

![Highlighted ledger showing a crate pickup](screenshots/dock-guidance.png)

### Cargo labels

![Cargo icons](screenshots/cargo-labels.png)

### Noticeboard recommendations

![Recommended courier offer outlined in green](screenshots/noticeboard-offers.png)
