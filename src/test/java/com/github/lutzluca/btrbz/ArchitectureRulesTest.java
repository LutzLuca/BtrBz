package com.github.lutzluca.btrbz;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Architecture layer boundaries")
final class ArchitectureRulesTest {

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importProductionClasses() {
        productionClasses = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(location -> !location.contains("/uiPreview/"))
            .importPackages("com.github.lutzluca.btrbz");
    }

    @Test
    void coflnetClientStaysFreeOfMinecraftAndFeatureUiDependencies() {
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("com.github.lutzluca.btrbz.data.coflnet..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "net.minecraft..",
                "com.mojang..",
                "net.fabricmc..",
                "com.github.lutzluca.btrbz.core..",
                "com.github.lutzluca.btrbz.screen..")
            .check(productionClasses);
    }

    @Test
    void npcDataStaysFreeOfMinecraftAndFeatureUiDependencies() {
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("com.github.lutzluca.btrbz.data.npc..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "net.minecraft..",
                "com.mojang..",
                "net.fabricmc..",
                "com.github.lutzluca.btrbz.core..",
                "com.github.lutzluca.btrbz.screen..")
            .check(productionClasses);
    }

    @Test
    void neuDataStaysFreeOfMinecraftFeatureUiAndConversionDependencies() {
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("com.github.lutzluca.btrbz.data.neu..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "net.minecraft..",
                "com.mojang..",
                "net.fabricmc..",
                "com.github.lutzluca.btrbz.core..",
                "com.github.lutzluca.btrbz.screen..",
                "com.github.lutzluca.btrbz.data.conversions..")
            .check(productionClasses);
    }

    @Test
    void sharedCachePrimitivesStayIndependentOfFeaturesAndMinecraft() {
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("com.github.lutzluca.btrbz.cache..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "net.minecraft..",
                "com.mojang..",
                "net.fabricmc..",
                "com.github.lutzluca.btrbz.core..",
                "com.github.lutzluca.btrbz.data..",
                "com.github.lutzluca.btrbz.screen..")
            .check(productionClasses);
    }

    @Test
    void uiKitStaysFreeOfFeatureAndMarketDataDependencies() {
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("com.github.lutzluca.btrbz.core.ui.kit..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.github.lutzluca.btrbz.core.widgets..",
                "com.github.lutzluca.btrbz.core.alert..",
                "com.github.lutzluca.btrbz.core.iteminfo..",
                "com.github.lutzluca.btrbz.core.trackedorders..",
                "com.github.lutzluca.btrbz.core.productinfo..",
                "com.github.lutzluca.btrbz.core.orderactions..",
                "com.github.lutzluca.btrbz.core.orderprotection..",
                "com.github.lutzluca.btrbz.core.orderdisplay..",
                "com.github.lutzluca.btrbz.core.orderbook..",
                "com.github.lutzluca.btrbz.core.fliphelper..",
                "com.github.lutzluca.btrbz.core.commands..",
                "com.github.lutzluca.btrbz.core.config..",
                "com.github.lutzluca.btrbz.core.chat..",
                "com.github.lutzluca.btrbz.core.appearance..",
                "com.github.lutzluca.btrbz.data..")
            .check(productionClasses);
    }

    @Test
    void runtimeLifecycleStaysDecoupledFromUiAndWidgets() {
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("com.github.lutzluca.btrbz.core.runtime..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.github.lutzluca.btrbz.core.ui..",
                "com.github.lutzluca.btrbz.core.widgets..")
            .check(productionClasses);
    }
}
