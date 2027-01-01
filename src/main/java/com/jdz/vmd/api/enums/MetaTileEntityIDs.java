package com.jdz.vmd.api.enums;

/** 机器编号。26766 和 26774 至 26779 曾属于已删除的机器，不能再用，否则旧存档里的机器会变成别的机器。 */
public enum MetaTileEntityIDs {

    VoidMinerEX1Controller(26763),
    VoidMinerEX2Controller(26764),
    VoidMinerEX3Controller(26765),
    // 26766 不能用。
    VoidFluidDrillerIron(26767),
    VoidFluidDrillerSteel(26768),
    VoidFluidDrillerTitanium(26769),
    VoidFluidDrillerNaquadah(26770),
    VoidFluidDrillerInfinity(26771),
    VoidFluidPumpWooden(26772),
    VoidMinerWooden(26773),
    // 26774 至 26779 不能用。下一个可用编号是 26781。
    SurfacePlanetaryGasSiphonController(26780);

    public final int ID;

    MetaTileEntityIDs(int ID) {
        this.ID = ID;
    }
}
