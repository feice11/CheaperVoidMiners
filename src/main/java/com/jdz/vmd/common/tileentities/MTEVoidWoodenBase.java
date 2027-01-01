package com.jdz.vmd.common.tileentities;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.jdz.vmd.common.gui.MTEVoidWoodenBaseGui;

import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.ITexture;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.recipe.BasicUIProperties;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility;

/** 木质机器的基类，沿用 GT 单方块机器的界面和运行流程，不耗电，产物不自动输出。 */
public abstract class MTEVoidWoodenBase extends MTEBasicMachine {

    public static final int PRODUCTION_CYCLE_TICKS = 200;
    public static final int PRODUCTION_AMOUNT_MB = 100;
    public static final int TANK_CAPACITY_MB = 8000;

    /** 木质虚空矿机的输出槽数。 */
    public static final int OUTPUT_SLOT_COUNT = 6;

    private static final Logger LOG = LogManager.getLogger("CheaperVoidMiners");

    public MTEVoidWoodenBase(int aID, String aName, String aNameRegional, String aDescription, int aInputSlotCount,
        int aOutputSlotCount) {
        // 电流必须传 1，GT 不接受 0。mEUt 始终为 0，所以不会耗电。
        super(aID, aName, aNameRegional, 0, 1, aDescription, aInputSlotCount, aOutputSlotCount);
    }

    public MTEVoidWoodenBase(String aName, String[] aDescription, ITexture[][][] aTextures, int aInputSlotCount,
        int aOutputSlotCount) {
        super(aName, 0, 1, aDescription, aTextures, aInputSlotCount, aOutputSlotCount);
    }

    // ==== 槽位 ====

    /** 电路放在输入槽前面的专用槽。GT 会清理输入槽里数量为 0 的物品，幽灵电路放在那里会被清掉。 */
    @Override
    public int getCircuitSlot() {
        return getInputSlot() - 1;
    }

    /** 在界面上显示 GT 的幽灵电路槽，真实的编程电路也能放入，不会消耗。 */
    @Override
    public boolean allowSelectCircuit() {
        return true;
    }

    /** 关闭输入槽。界面上不显示它，不关闭的话管道会往里塞东西。 */
    @Override
    public boolean isValidSlot(int aIndex) {
        if (aIndex == getInputSlot()) return false;
        return super.isValidSlot(aIndex);
    }

    // ==== 不耗电 ====

    @Override
    public boolean isElectric() {
        return false;
    }

    @Override
    public boolean isEnetInput() {
        return false;
    }

    @Override
    public boolean isInputFacing(ForgeDirection side) {
        return false;
    }

    @Override
    public long maxEUStore() {
        return 0;
    }

    @Override
    public long maxEUInput() {
        return 0;
    }

    @Override
    public int rechargerSlotCount() {
        return 0;
    }

    @Override
    public int dechargerSlotCount() {
        return 0;
    }

    @Override
    public boolean doesAutoOutput() {
        return false;
    }

    @Override
    public boolean doesAutoOutputFluids() {
        return false;
    }

    @Override
    public boolean canHaveInsufficientEnergy() {
        return false;
    }

    @Override
    public boolean hasEnoughEnergyToCheckRecipe() {
        return true;
    }

    @Override
    protected boolean drainEnergyForProcess(long aEUt) {
        return true;
    }

    @Override
    public boolean willExplodeInRain() {
        return false;
    }

    // ==== 贴图：木质机械方块加正面图案 ====

    protected abstract ITexture getFrontOverlay();

    private ITexture[] getBodyTexture() {
        return new ITexture[] { TextureFactory.of(woodenCasingBlock(), woodenCasingMeta()) };
    }

    private ITexture[] getFrontTexture() {
        return new ITexture[] { TextureFactory.of(woodenCasingBlock(), woodenCasingMeta()), getFrontOverlay() };
    }

    private static Block woodenCasingBlock() {
        return ItemList.WoodenCasing.getBlock();
    }

    private static int woodenCasingMeta() {
        return ItemList.WoodenCasing.get(0)
            .getItemDamage();
    }

    @Override
    public ITexture[] getSideFacingActive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getSideFacingInactive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getFrontFacingActive(byte aColor) {
        return getFrontTexture();
    }

    @Override
    public ITexture[] getFrontFacingInactive(byte aColor) {
        return getFrontTexture();
    }

    @Override
    public ITexture[] getTopFacingActive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getTopFacingInactive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getBottomFacingActive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getBottomFacingInactive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getBottomFacingPipeActive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getBottomFacingPipeInactive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getTopFacingPipeActive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getTopFacingPipeInactive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getSideFacingPipeActive(byte aColor) {
        return getBodyTexture();
    }

    @Override
    public ITexture[] getSideFacingPipeInactive(byte aColor) {
        return getBodyTexture();
    }

    // ==== 界面 ====

    /** GT 默认用旧界面，返回 true 才会调用 {@link #buildUI}。 */
    @Override
    protected boolean useMui2() {
        return true;
    }

    protected int getFluidOutputSlotCount() {
        return 0;
    }

    @Override
    protected BasicUIProperties getUIProperties() {
        // 不用配方表的界面设置，它是给 NEI 用的。
        return BasicUIProperties.builder()
            .maxItemInputs(mInputSlotCount)
            .maxItemOutputs(mOutputItems.length)
            .maxFluidInputs(0)
            .maxFluidOutputs(getFluidOutputSlotCount())
            .build();
    }

    @Override
    public ModularPanel buildUI(PosGuiData guiData, PanelSyncManager syncManager, UISettings uiSettings) {
        return new MTEVoidWoodenBaseGui(this, getUIProperties()).build(guiData, syncManager, uiSettings);
    }

    // ==== 生产 ====

    /**
     * 选择产物并设置周期，周期结束后由基类放入输出槽或储罐。
     *
     * @return {@link MTEBasicMachine} 的 {@code FOUND_*} 常量之一
     */
    @Override
    public abstract int checkRecipe();

    /** 看似多余，不能删：不在本类声明的话，混淆后调用处会留下未映射的方法名，在游戏中抛出 {@code NoSuchMethodError}。 */
    @Override
    public int getInventoryStackLimit() {
        return 64;
    }

    /**
     * 是否有输出槽能放下这批产物，与基类实际放入时的规则一致。
     * GT 的 {@code canOutput} 只看对应位置的槽，随机产出不同矿石时会误判为已满。
     */
    protected boolean hasRoomFor(@Nullable ItemStack output) {
        if (output == null) return true;
        final int stackLimit = getInventoryStackLimit();
        for (ItemStack slot : getAllOutputs()) {
            if (slot == null) return true;
            if (GTUtility.areStacksEqual(slot, output, false)
                && slot.stackSize + output.stackSize <= Math.min(slot.getMaxStackSize(), stackLimit)) return true;
        }
        return false;
    }

    /**
     * 登记产物，周期结束时由 GT 放入输出槽。不能直接写输出槽，会提前产出并绕过堆叠上限。
     *
     * @return 上一批还没有放入时为 {@code false}，不覆盖
     */
    protected boolean tryStoreOutput(ItemStack output) {
        if (mOutputItems[0] != null) return false;
        mOutputItems[0] = output;
        return true;
    }

    /** 周期 tick 数，木质虚空矿机会覆写成 100。 */
    protected int getProductionCycleTicks() {
        return PRODUCTION_CYCLE_TICKS;
    }

    /** 编程电路的编号，没有电路时为 0。 */
    protected int readCircuitConfig() {
        final ItemStack circuit = mInventory[getCircuitSlot()];
        return IntegratedCircuitInputs.isIntegratedCircuit(circuit) ? circuit.getItemDamage() : 0;
    }

    protected static Logger log() {
        return LOG;
    }
}
