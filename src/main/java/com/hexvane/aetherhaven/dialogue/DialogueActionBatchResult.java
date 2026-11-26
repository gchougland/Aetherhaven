package com.hexvane.aetherhaven.dialogue;

import java.util.UUID;
import javax.annotation.Nullable;

/** Aggregated outcome from running a list of dialogue actions in order. */
public final class DialogueActionBatchResult implements com.hexvane.aetherhaven.api.DialogueOutcome {
    private boolean closeDialogue;
    @Nullable
    private String gotoNodeId;
    @Nullable
    private String openBarterShopAfterClose;

    private boolean openBlacksmithRepairAfterClose;

    private boolean openGeodePageAfterClose;

    private boolean openJewelryAppraisalAfterClose;

    private boolean jewelryAppraisalChargeGold = true;

    private boolean openPropShopAfterClose;

    @Nullable
    private UUID openPropShopTownId;

    private boolean openTreeClimbLeaderboardAfterClose;

    private boolean openHallowsEveLeaderboardAfterClose;

    private boolean openMarketLeaderboardAfterClose;

    private boolean openSnowballLeaderboardAfterClose;

    @Nullable
    private Runnable afterClose;

    public boolean isCloseDialogue() {
        return closeDialogue;
    }

    @Override
    public void setCloseDialogue(boolean closeDialogue) {
        this.closeDialogue = closeDialogue;
    }

    @Nullable
    public String getGotoNodeId() {
        return gotoNodeId;
    }

    public void setGotoNodeId(@Nullable String gotoNodeId) {
        this.gotoNodeId = gotoNodeId;
    }

    @Override
    public void goTo(@Nullable String nodeId) {
        setGotoNodeId(nodeId == null || nodeId.isBlank() ? null : nodeId.trim());
    }

    @Nullable
    public String getOpenBarterShopAfterClose() {
        return openBarterShopAfterClose;
    }

    public void setOpenBarterShopAfterClose(@Nullable String openBarterShopAfterClose) {
        this.openBarterShopAfterClose = openBarterShopAfterClose;
    }

    public boolean isOpenBlacksmithRepairAfterClose() {
        return openBlacksmithRepairAfterClose;
    }

    public void setOpenBlacksmithRepairAfterClose(boolean openBlacksmithRepairAfterClose) {
        this.openBlacksmithRepairAfterClose = openBlacksmithRepairAfterClose;
    }

    public boolean isOpenGeodePageAfterClose() {
        return openGeodePageAfterClose;
    }

    public void setOpenGeodePageAfterClose(boolean openGeodePageAfterClose) {
        this.openGeodePageAfterClose = openGeodePageAfterClose;
    }

    public boolean isOpenJewelryAppraisalAfterClose() {
        return openJewelryAppraisalAfterClose;
    }

    public void setOpenJewelryAppraisalAfterClose(boolean openJewelryAppraisalAfterClose) {
        this.openJewelryAppraisalAfterClose = openJewelryAppraisalAfterClose;
    }

    public boolean isJewelryAppraisalChargeGold() {
        return jewelryAppraisalChargeGold;
    }

    public void setJewelryAppraisalChargeGold(boolean jewelryAppraisalChargeGold) {
        this.jewelryAppraisalChargeGold = jewelryAppraisalChargeGold;
    }

    public boolean isOpenPropShopAfterClose() {
        return openPropShopAfterClose;
    }

    public void setOpenPropShopAfterClose(boolean openPropShopAfterClose) {
        this.openPropShopAfterClose = openPropShopAfterClose;
    }

    @Nullable
    public UUID getOpenPropShopTownId() {
        return openPropShopTownId;
    }

    public void setOpenPropShopTownId(@Nullable UUID openPropShopTownId) {
        this.openPropShopTownId = openPropShopTownId;
    }

    public boolean isOpenTreeClimbLeaderboardAfterClose() {
        return openTreeClimbLeaderboardAfterClose;
    }

    public void setOpenTreeClimbLeaderboardAfterClose(boolean openTreeClimbLeaderboardAfterClose) {
        this.openTreeClimbLeaderboardAfterClose = openTreeClimbLeaderboardAfterClose;
    }

    public boolean isOpenHallowsEveLeaderboardAfterClose() {
        return openHallowsEveLeaderboardAfterClose;
    }

    public void setOpenHallowsEveLeaderboardAfterClose(boolean openHallowsEveLeaderboardAfterClose) {
        this.openHallowsEveLeaderboardAfterClose = openHallowsEveLeaderboardAfterClose;
    }

    public boolean isOpenMarketLeaderboardAfterClose() {
        return openMarketLeaderboardAfterClose;
    }

    public void setOpenMarketLeaderboardAfterClose(boolean openMarketLeaderboardAfterClose) {
        this.openMarketLeaderboardAfterClose = openMarketLeaderboardAfterClose;
    }

    public boolean isOpenSnowballLeaderboardAfterClose() {
        return openSnowballLeaderboardAfterClose;
    }

    public void setOpenSnowballLeaderboardAfterClose(boolean openSnowballLeaderboardAfterClose) {
        this.openSnowballLeaderboardAfterClose = openSnowballLeaderboardAfterClose;
    }

    /**
     * Optional work to run after dialogue closes (via {@code world.execute}), e.g. opening another mod's CustomUI.
     * Prefer this over opening pages synchronously inside a dialogue action handler.
     */
    @Nullable
    public Runnable getAfterClose() {
        return afterClose;
    }

    @Override
    public void setAfterClose(@Nullable Runnable afterClose) {
        this.afterClose = afterClose;
    }

    public boolean hasAfterClose() {
        return afterClose != null;
    }
}
