package ctr.Shaytan.modules;

import ctr.Shaytan.modules.combat.*;
import ctr.Shaytan.modules.render.*;
import ctr.Shaytan.modules.misc.*;
import ctr.Shaytan.modules.movement.*;
import ctr.Shaytan.modules.player.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class FunctionManager {

    public static final List<Function> functions = new CopyOnWriteArrayList<>();
    public final ClickGUI clickGUI;
    public final HUD hud;
    public final Optimizer optimizer;
    public final ClientSounds clientSounds;
    public final NameProtect nameProtect;
    public final SwingAnimations swingAnimations;
    public final ViewModel viewModel;
    public final Trails trails;
    public final Particles particles;
    public final TargetESP targetESP;
    public final ESP esp;
    public final Hotbar hotbar;
    public final CustomInventory customInventory;
    public final Freecam freecam;
    public final Cosmetics cosmetics;
    public final ItemScroller itemScroller;
    public final AntiAFK antiAFK;
    public final UnHook unHook;
    public final FullBright fullBright;
    public final ItemPhysic itemPhysic;
    public final FreeLook freeLook;
    public final NameTags nameTags;
    public final AspectRatio aspectRatio;
    public final World customWorld;
    public final ctr.Shaytan.modules.player.AutoSchematica autoSchematica;
    public final NoRender noRender;
    public final AutoSprint autoSprint;
    public final CrossHair crossHair;
    public final Zoom zoom;
    public final BlockHighLight blockHighLight;
    public final ServerRPSpoff serverRPSpoff;
    public final ItemChecker itemChecker;

    public FunctionManager() {
        functions.addAll(Arrays.asList(
                //Combat
                new AutoClicker(),
                new NeuroAura(),
                new AutoTotem(),
                new ctr.Shaytan.modules.misc.MiddleClickFriend(), // раньше перки: колёсико на игроке — это друг
                new MiddleClickPearl(),
                new TrainingDummy(),

                //Misc
                unHook = new UnHook(),
                optimizer = new Optimizer(),
                clientSounds = new ClientSounds(),
                new DeathCoords(),
                serverRPSpoff = new ServerRPSpoff(),
                antiAFK = new AntiAFK(),
                nameProtect = new NameProtect(),
                itemChecker = new ItemChecker(),
                new ChestSearch(),
                new PlayerFinder(),
                new AutoRespawn(),
                new AutoLogin(),
                new KeepFocus(),
                new AnvilFormat(),
                new KeyBinder(),
                new StrongholdFinder(),
                
                //Movement
                autoSprint = new AutoSprint(),
                freeLook = new FreeLook(),
                freecam = new Freecam(),
                new Flight(),
                new ElytraFlight(),
                new BoatFly(),
                new FastSwim(),
                
                //Player
                new NoDelay(),
                itemScroller = new ItemScroller(),
                new PerfectTime(),
                new Scaffold(),
                new AutoFarm(),
                new AutoTreeFarm(),
                new AutoEat(),
                new AutoTool(),
                new ChestStealer(),
                autoSchematica = new ctr.Shaytan.modules.player.AutoSchematica(),
                new NetheriteMiner(),
                new NetherHighway(),
                new AutoReplant(),
                new AutoWater(),
                new NoFall(),
                new FastBreak(),
                
                //Render
                clickGUI = new ClickGUI(),
                hud = new HUD(),
                new Cape(),
                swingAnimations = new SwingAnimations(),
                viewModel = new ViewModel(),
                new ChunkAnimator(),
                aspectRatio = new AspectRatio(),
                crossHair = new CrossHair(),
                zoom = new Zoom(),
                fullBright = new FullBright(),
                customWorld = new World(),
                noRender = new NoRender(),
                itemPhysic = new ItemPhysic(),
                nameTags = new NameTags(),
                blockHighLight = new BlockHighLight(),
                new JumpCircles(),
                new EnchantGlint(),
                new ItemGlow(),
                new HandAura(),
                new Chams(),
                new BreakTimer(),
                new KillEffects(),
                new Animations(),
                trails = new Trails(),
                particles = new Particles(),
                cosmetics = new Cosmetics(),
                esp = new ESP(),
                hotbar = new Hotbar(),
                customInventory = new CustomInventory(),
                new InventoryHUD(),
                new ShulkerPreview(),
                new Xray(),
                new PearlPrediction(),
                new PearlFx(),
                new HitFx(),
                new ctr.Shaytan.modules.render.HitColor(),
                new Durability(),
                targetESP = new TargetESP()
        ));
    }

    public List<Function> getFunctions() {
        return functions;
    }

    public List<Function> getFunctions(Type category) {
        List<Function> functions = new ArrayList<>();
        for (Function function : getFunctions()) {
            if (function.getCategory() == category) {
                functions.add(function);
            }

        }
        return functions;
    }

    public static Function get(String name) {
        for (Function function : functions) {
            if (function != null && function.name.equalsIgnoreCase(name)) {
                return function;
            }
        }
        return null;
    }
}
