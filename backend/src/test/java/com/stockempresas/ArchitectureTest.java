package com.stockempresas;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClass.Predicates;
import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Each package under com.stockempresas is a module. A new one is covered without touching this class. */
@AnalyzeClasses(packages = "com.stockempresas", importOptions = DoNotIncludeTests.class)
class ArchitectureTest {

	@ArchTest
	static final ArchRule modulesHaveNoCycles = slices().matching("com.stockempresas.(*)..")
		.should().beFreeOfCycles();

	@ArchTest
	static final ArchRule sharedKnowsNoModule = noClasses().that().resideInAPackage("com.stockempresas.shared..")
		.should().dependOnClassesThat(Predicates.resideInAPackage("com.stockempresas..")
			.and(Predicates.resideOutsideOfPackage("com.stockempresas.shared..")));

	/** A purchase becomes a shipment. The shipment only keeps its number, so it also works without one. */
	@ArchTest
	static final ArchRule shipmentsDoNotKnowThePurchases = noClasses().that()
		.resideInAPackage("com.stockempresas.shipment..")
		.should().dependOnClassesThat().resideInAPackage("com.stockempresas.purchase..");

	/** The notices are the end of the chain: the network calls account, and no module calls it. */
	@ArchTest
	static final ArchRule noModuleCallsTheNetwork = noClasses().that().resideOutsideOfPackage("com.stockempresas.network..")
		.should().dependOnClassesThat().resideInAPackage("com.stockempresas.network..");

	/** The activity only reads what the others saved. */
	@ArchTest
	static final ArchRule noModuleDependsOnTheActivity = noClasses().that().resideOutsideOfPackage("com.stockempresas.activity..")
		.should().dependOnClassesThat().resideInAPackage("com.stockempresas.activity..");

	/** A purchase needs its companies, so "account" asks through SellingGuard and never knows who answers. */
	@ArchTest
	static final ArchRule accountDoesNotKnowThePurchases = noClasses().that()
		.resideInAPackage("com.stockempresas.account..")
		.should().dependOnClassesThat().resideInAPackage("com.stockempresas.purchase..");

}
