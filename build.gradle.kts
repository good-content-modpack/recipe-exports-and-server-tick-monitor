import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile
import org.objectweb.asm.*

plugins {
    java
    `maven-publish`
    id("net.minecraftforge.gradle") version "6.0.54"
    id("org.spongepowered.mixin") version "0.7.38"
}

group = property("mod_group_id") as String
version = property("mod_version") as String

base {
    archivesName.set("recipe-exports-and-server-tick-monitor")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(17))
    withSourcesJar()
}

minecraft {
    mappings("official", property("minecraft_version") as String)
    copyIdeResources = true

    runs {
        configureEach {
            workingDirectory(project.file("run"))
            property("forge.logging.console.level", "info")
            mods {
                create(property("mod_id") as String) {
                    source(sourceSets.main.get())
                }
            }
        }
        create("client")
        create("server") { arg("--nogui") }
    }
}

// Native fixture APIs are compile-only and never enter the production diagnostic archive.
// Canonical source preparation supplies immutable verified stages; standalone source checks
// use the declared sibling stages, never a silently stale bundled production JAR.
data class FixtureProvider(val repository: String, val version: String, val identity: String)
val fixtureProviders = listOf(
    FixtureProvider("diet-nutrition-and-metabolism", "0.1.1", "physiology"),
    FixtureProvider("dynamic-trees-and-fruits-delight-wild-fruit-trees-and-berry-bushes", "0.1.1", "wildfruit"),
    FixtureProvider("malum-spirit-shard-trading", "1.0.1", "commerce"),
    FixtureProvider("scout-your-spawn", "1.0.0", "spawns"),
    FixtureProvider("cross-mod-fixes-and-tweaks", "0.1.9", "compat"),
    FixtureProvider("complicated-bees-visible-foraging", "0.1.0", "swarms"),
    FixtureProvider("better-arena-trials", "0.1.0", "arena"),
    FixtureProvider("deaths-door-injuries-and-treatment", "1.0.0", "door"),
    FixtureProvider("per-life-rpg-stats", "1.0.1", "rpg"),
    FixtureProvider("player-footprints-and-death-echoes", "0.1.0", "traces"),
    FixtureProvider("better-airtight-machines", "0.1.0", "airtight"),
    FixtureProvider("better-chemlib-hazards", "0.2.0", "hazards"),
    FixtureProvider("create-transmission-losses", "0.1.0", "kineticloss"),
    FixtureProvider("oc2r-create-machine-controls", "0.1.0", "oc2controls"),
    FixtureProvider("oc2r-wireless-cards-and-relays", "1.0.0", "wireless"),
    FixtureProvider("better-buried-encounters", "0.1.0", "buried"),
    FixtureProvider("unearthed-tillable-regolith", "0.1.0", "regolith"),
    FixtureProvider("dynamic-trees-for-malum", "1.0.1", "malum"),
    FixtureProvider("smoldering-and-charred-blocks", "0.1.0", "wildfire")
)
val fixtureProviderDirectory = providers.environmentVariable("BC_CUSTOM_MOD_JAR_DIR").orNull
require(fixtureProviderDirectory == null || fixtureProviderDirectory.isNotBlank()) { "BC_CUSTOM_MOD_JAR_DIR must not be blank" }
repositories {
    fixtureProviders.forEach { provider ->
        ivy {
            name = "${provider.identity}FixtureProvider"
            url = uri(fixtureProviderDirectory?.let(::file) ?: if (provider.identity == "spawns")
                file("../../good-content-modpack/mods") else file("../${provider.repository}/build/libs"))
            patternLayout { artifact("[artifact]-[revision].[ext]") }
            metadataSources { artifact() }
            content { includeGroup("goodcontent.fixture.${provider.identity}") }
        }
    }
    maven("https://maven.minecraftforge.net")
    maven("https://maven.createmod.net")
    maven("https://maven.ithundxr.dev/mirror")
    maven("https://maven.tterrag.com/")
    maven("https://api.modrinth.com/maven") { content { includeGroup("maven.modrinth") } }
    maven("https://www.cursemaven.com") { content { includeGroup("curse.maven") } }
    mavenCentral()
}

dependencies {
    minecraft("net.minecraftforge:forge:${property("minecraft_version")}-${property("forge_version")}")
    compileOnly(fg.deobf("curse.maven:architectury-api-419699:5137938"))
    compileOnly(fg.deobf("curse.maven:distant-horizons-508933:10154159"))
    // Display-only public API; optional provider is not bundled in the runtime JAR.
    compileOnly(fg.deobf("curse.maven:pneumaticcraft-repressurized-281849:8411196"))
    testImplementation(fg.deobf("curse.maven:pneumaticcraft-repressurized-281849:8411196"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
}

tasks.processResources {
    val props = mapOf(
        "minecraft_version" to project.property("minecraft_version"),
        "forge_version" to project.property("forge_version"),
        "mod_id" to project.property("mod_id"),
        "mod_name" to project.property("mod_name"),
        "mod_version" to project.property("mod_version")
    )
    inputs.properties(props)
    filesMatching(listOf("META-INF/mods.toml", "pack.mcmeta")) { expand(props) }
}

tasks.named<Jar>("jar") {
    exclude("better_runtime_test_support.*")
    destinationDirectory.set(layout.buildDirectory.dir("production-intermediate"))
    finalizedBy("reobfJar")
}

val reobfuscatedRuntime = layout.buildDirectory.file("reobfJar/output.jar")
val stagedRuntime = layout.buildDirectory.file(base.archivesName.map { "libs/$it-$version.jar" })
tasks.configureEach {
    if (name == "reobfJar") doFirst { Files.deleteIfExists(reobfuscatedRuntime.get().asFile.toPath()) }
}
val stageRuntimeJar by tasks.registering {
    dependsOn(tasks.named("reobfJar"))
    inputs.file(reobfuscatedRuntime)
    outputs.file(stagedRuntime)
    doLast {
        val source = reobfuscatedRuntime.get().asFile.toPath()
        require(Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS) && Files.size(source) > 0) {
            "Missing exact reobfuscated runtime JAR: $source"
        }
        val target = stagedRuntime.get().asFile.toPath()
        Files.createDirectories(target.parent)
        val incoming = Files.createTempFile(target.parent, ".runtime-", ".jar")
        try {
            Files.copy(source, incoming, StandardCopyOption.REPLACE_EXISTING)
            Files.move(incoming, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(incoming)
        }
    }
}

tasks.named("assemble") { dependsOn(stageRuntimeJar) }

// Native-free support logic is executable by JUnit without loading the Forge adapter.
val testSupportPure = sourceSets.create("testSupportPure")
dependencies { add(testSupportPure.compileOnlyConfigurationName, "com.google.code.gson:gson:2.10") }
sourceSets.test {
    compileClasspath += testSupportPure.output
    runtimeClasspath += testSupportPure.output
}
// Observational fixture supplement only; excluded from production and candidate archives.
val testSupport = sourceSets.create("testSupport") {
    compileClasspath += testSupportPure.output + sourceSets.main.get().output + sourceSets.main.get().compileClasspath
    runtimeClasspath += output + compileClasspath
}
configurations[testSupport.compileOnlyConfigurationName].extendsFrom(configurations.compileOnly.get())
// ForgeGradle resolves every fg.deobf dependency through a shared __obfuscated configuration.
// Do not make ordinary production/unit builds resolve the optional nonshipping supplement's SDKs.
val withTestSupport = providers.gradleProperty("withTestSupport").map(String::toBooleanStrict).getOrElse(false)
if (!withTestSupport) {
    // ForgeGradle may wire source-set compilation into ordinary test/reobfuscation graphs.
    // Keep the optional native sources/resources out of those graphs, not merely their SDKs.
    testSupport.java.setSrcDirs(emptyList<String>())
    testSupport.resources.setSrcDirs(emptyList<String>())
}
if (withTestSupport) dependencies {
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:untamed-wilds-au-naturel-1399279:7441092"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:the-deep-void-982999:10193940"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:starcatcher-1357603:10265816"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("com.simibubi.create:create-1.20.1:6.0.8-291:slim"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("net.createmod.ponder:Ponder-Forge-1.20.1:1.0.92"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("com.tterrag.registrate:Registrate:MC1.20-1.3.3"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("maven.modrinth:F1gm4RsH:2.2.13"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:explosion-overhaul-a-new-level-of-destruction-1296203:7659431"))
    add(testSupport.compileOnlyConfigurationName, "org.jetbrains.kotlin:kotlin-stdlib:2.0.0")
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:curios-309927:6418456"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:diet-443570:4813904"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:thirst-was-taken-679270:6660408"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:complicated-bees-1100137:8277762"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:emi-580555:8081375"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:lootr-361276:7263076"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:sophisticated-backpacks-422301:10219307"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:sophisticated-core-618298:10158083"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:oculus-581495:6020952"))
    add(testSupport.compileOnlyConfigurationName, fg.deobf("curse.maven:dynamic-trees-252818:8227003"))
    fixtureProviders.forEach { provider ->
        add(testSupport.compileOnlyConfigurationName,
            fg.deobf("goodcontent.fixture.${provider.identity}:${provider.repository}:${provider.version}"))
    }
    // The existing standalone onboarding SDK remains a declared bundled input; canonical
    // preparation overrides it with the verified stage. Named Ivy modules above are required
    // because ForgeGradle cannot deobfuscate files(...) self-resolving dependencies.
    add(testSupport.annotationProcessorConfigurationName, "org.spongepowered:mixin:0.8.5:processor")
}
if (withTestSupport) mixin { add(testSupport, "better_runtime_test_support.refmap.json") }
val testSupportJar by tasks.registering(Jar::class) {
    archiveFileName.set("better-runtime-test-support.jar")
    from(testSupport.output, testSupportPure.output)
    doFirst { manifest.attributes["MixinConfigs"] = "better_runtime_test_support.mixins.json,better_runtime_offline_fixture.mixins.json" }
}
if (withTestSupport) {
    reobf { create("testSupportJar") { libraries.from(sourceSets.main.get().output, sourceSets.main.get().compileClasspath, testSupport.compileClasspath) } }
    testSupportJar { finalizedBy("reobfTestSupportJar") }
    tasks.named("reobfTestSupportJar") { mustRunAfter(stageRuntimeJar) }
} else {
    tasks.register("reobfTestSupportJar") { description = "Native fixture remapping (requires -PwithTestSupport=true)" }
}
val verifyTestSupportIsolation by tasks.registering {
    if (withTestSupport) dependsOn(tasks.named("reobfJar"), tasks.named("reobfTestSupportJar"))
    doLast {
        ZipFile(layout.buildDirectory.file("reobfJar/output.jar").get().asFile).use { jar ->
            require(jar.entries().asSequence().none { it.name.contains("runtimetestsupport") || it.name.contains("better_runtime_test_support") }) { "Diagnostic supplement leaked into production" }
        }
        ZipFile(testSupportJar.get().archiveFile.get().asFile).use { jar ->
            val config=jar.getInputStream(requireNotNull(jar.getEntry("better_runtime_test_support.mixins.json"))).reader().use { com.google.gson.JsonParser.parseReader(it).asJsonObject }
            val worldObservers = listOf("ExplosionRadiusAccess", "BuriedTrackerObservationMixin", "BuriedSpawnerObservationMixin", "NativeEngineObservationMixin", "NativeCraterObservationMixin")
            require(config.get("package").asString == "com.goodcontent.runtimetestsupport.mixin") { "Unexpected observer package" }
            require(config.getAsJsonArray("mixins").map { it.asString } == listOf("diagnostics.NonfiniteRotationMixin","diagnostics.UntamedSpeciesObservationMixin") + worldObservers.map { "gameplay.$it" }) { "Unexpected diagnostic observers" }
            val gameplayObservers = listOf("GameplayParticleMixin", "GameplayCutMixin")
            val clientHooks = gameplayObservers + listOf("GameplayCutDriverMixin", "GameplayCutIdleReleaseMixin", "LifecycleClientPositionMixin")
            require(config.getAsJsonArray("client").map { it.asString } == clientHooks.map { "diagnostics.$it" }) { "Unexpected gameplay hooks" }
            val refmap=jar.getInputStream(requireNotNull(jar.getEntry("better_runtime_test_support.refmap.json"))).reader().use { com.google.gson.JsonParser.parseReader(it).asJsonObject }
            for(mapping in listOf(refmap.getAsJsonObject("mappings"),refmap.getAsJsonObject("data").getAsJsonObject("searge"))) {
                val radius=mapping.getAsJsonObject("com/goodcontent/runtimetestsupport/mixin/gameplay/ExplosionRadiusAccess")
                require(radius.get("radius").asString == "f_46017_:F") { "Native Explosion radius accessor is unmapped" }
                val rotation=mapping.getAsJsonObject("com/goodcontent/runtimetestsupport/mixin/diagnostics/NonfiniteRotationMixin")
                require(rotation.get("setYRot(F)V").asString == "Lnet/minecraft/world/entity/Entity;m_146922_(F)V" && rotation.get("setXRot(F)V").asString == "Lnet/minecraft/world/entity/Entity;m_146926_(F)V") { "Rotation observers are unmapped" }
                val idle = mapping.getAsJsonObject("com/goodcontent/runtimetestsupport/mixin/diagnostics/GameplayCutIdleReleaseMixin")
                require(idle.get("continueAttack(Z)V").asString == "Lnet/minecraft/client/Minecraft;m_91386_(Z)V" &&
                    idle.get("Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;stopDestroyBlock()V").asString == "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;m_105276_()V") { "Idle release target drift" }
                for (name in clientHooks) {
                    val hooks = mapping.getAsJsonObject("com/goodcontent/runtimetestsupport/mixin/diagnostics/$name")
                    require(hooks != null && hooks.entrySet().any { it.value.asString.contains(";m_") }) { "Gameplay hook $name has no mapped native method" }
                }
            }
            val observerClasses = (listOf("NonfiniteRotationMixin","UntamedSpeciesObservationMixin", "LifecycleClientPositionMixin", "GameplayCutIdleReleaseMixin") + gameplayObservers).map { "diagnostics/$it" } + worldObservers.map { "gameplay/$it" }
            for(name in observerClasses) jar.getInputStream(requireNotNull(jar.getEntry("com/goodcontent/runtimetestsupport/mixin/$name.class"))).use { input ->
                ClassReader(input).accept(object:ClassVisitor(Opcodes.ASM9){
                    override fun visitMethod(access:Int,method:String?,descriptor:String?,signature:String?,exceptions:Array<out String>?):MethodVisitor=object:MethodVisitor(Opcodes.ASM9){
                        override fun visitAnnotation(descriptor:String,visible:Boolean):AnnotationVisitor? = if(descriptor=="Lorg/spongepowered/asm/mixin/injection/Inject;")object:AnnotationVisitor(Opcodes.ASM9){override fun visit(key:String?,value:Any?){require(!(key=="cancellable"&&value==true)){"Observer can cancel gameplay"}}}else null
                        override fun visitFieldInsn(opcode:Int,owner:String,field:String,descriptor:String){require(opcode !in setOf(Opcodes.PUTFIELD,Opcodes.PUTSTATIC) || owner.startsWith("com/goodcontent/runtimetestsupport/")){"Observer writes native field"}}
                        override fun visitMethodInsn(opcode:Int,owner:String,method:String,descriptor:String,isInterface:Boolean){require(method !in setOf("cancel","setReturnValue","setYRot","setXRot","m_146922_","m_146926_","registerEntityData","getEntityData")){"Observer mutates native outcome/rotation/species"}}
                    }
                },ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
            }
            // Whale code has no native write/action/cancellation authority, including obfuscated calls.
            val whaleReads = setOf("getInstance", "m_91087_", "getConnection", "m_91403_", "m_104910_", "isConnected", "m_129536_",
                "getUUID", "m_20148_", "getType", "m_6095_", "level", "m_9236_",
                "getId", "m_19879_", "isRemoved", "m_213877_", "getEntity", "m_6815_",
                "dimension", "m_46472_", "location", "m_135782_", "getLevel", "getEntity")
            for (entry in jar.entries().asSequence().filter { it.name.startsWith("com/goodcontent/runtimetestsupport/whale/") && it.name.endsWith(".class") }) {
                jar.getInputStream(entry).use { input ->
                    ClassReader(input).accept(object : ClassVisitor(Opcodes.ASM9) {
                        override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? {
                            require(!descriptor.contains("mixin")) { "Whale observer cannot use mixins" }
                            return null
                        }
                        override fun visitMethod(access: Int, name: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
                            override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                                require(opcode !in setOf(Opcodes.PUTFIELD, Opcodes.PUTSTATIC) || owner.startsWith("com/goodcontent/runtimetestsupport/whale/")) { "Whale observer writes external field" }
                            }
                            override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                                require(name !in setOf("cancel", "setCanceled", "setResult", "setReturnValue")) { "Whale observer cancels native behavior" }
                                if (owner.startsWith("net/minecraft/") || owner.startsWith("net/minecraftforge/"))
                                    require(name in whaleReads || (owner == "net/minecraftforge/registries/IForgeRegistry" && name == "getKey") ||
                                        (owner == "net/minecraft/resources/ResourceLocation" && name == "toString" && descriptor == "()Ljava/lang/String;")) { "Whale observer action: $owner.$name" }
                            }
                        }
                    }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
                }
            }
            // The only reviewed gameplay mutation is the explicit bound native hold driver.
            // Keep it separate from the read-only observers; prohibit any other method call,
            // field mutation, injection target or priority in this small cancellation hook.
            jar.getInputStream(requireNotNull(jar.getEntry("com/goodcontent/runtimetestsupport/mixin/diagnostics/GameplayCutDriverMixin.class"))).use { input ->
                var priority = 0
                var injections = 0
                val cancellableTargets = mutableListOf<String>()
                val targets = mutableListOf<String>()
                ClassReader(input).accept(object : ClassVisitor(Opcodes.ASM9) {
                    override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? =
                        if (descriptor == "Lorg/spongepowered/asm/mixin/Mixin;") object : AnnotationVisitor(Opcodes.ASM9) {
                            override fun visit(name: String?, value: Any?) { if (name == "priority") priority = value as Int }
                        } else null
                    override fun visitMethod(access: Int, name: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? =
                            if (descriptor == "Lorg/spongepowered/asm/mixin/injection/Inject;") {
                                injections++
                                object : AnnotationVisitor(Opcodes.ASM9) {
                                    private var cancellable = false
                                    private val ownTargets = mutableListOf<String>()
                                    override fun visit(name: String?, value: Any?) { if (name == "cancellable") cancellable = value == true }
                                    override fun visitArray(name: String?): AnnotationVisitor? = if (name == "method") object : AnnotationVisitor(Opcodes.ASM9) {
                                        override fun visit(name: String?, value: Any?) { val target = value as String; ownTargets += target; targets += target }
                                    } else null
                                    override fun visitEnd() { if (cancellable) cancellableTargets += ownTargets }
                                }
                            } else null
                        override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                            require(opcode != Opcodes.PUTFIELD && opcode != Opcodes.PUTSTATIC) { "Hold hook writes a field" }
                        }
                        override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                            require((owner == "java/lang/Object" && name == "<init>" && descriptor == "()V") ||
                                (owner == "com/goodcontent/runtimetestsupport/gameplay/GameplayCutDriver" && name == "disarm" && descriptor == "()V") ||
                                (owner == "com/goodcontent/runtimetestsupport/gameplay/GameplayCutDriver" && name == "stop" && descriptor == "(Lnet/minecraft/client/Minecraft;)V") ||
                                (owner == "net/minecraft/client/Minecraft" && name in setOf("getInstance", "m_91087_") && descriptor == "()Lnet/minecraft/client/Minecraft;")) { "Unexpected hold-hook operation $owner.$name$descriptor" }
                        }
                    }
                }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
                require(priority == 2000 && injections == 2 && cancellableTargets.isEmpty() &&
                    targets.toSet() == setOf("startDestroyBlock", "stopDestroyBlock") && targets.size == 2) { "Hold hook escaped its reviewed release/new-target boundaries" }
            }
            // The offline launcher adapter is not a gameplay observer. It has one exact authlib
            // invocation redirect, is plugin/identity/empty-token bound, and cannot write native state.
            val offlineConfig = jar.getInputStream(requireNotNull(jar.getEntry("better_runtime_offline_fixture.mixins.json"))).reader().use { com.google.gson.JsonParser.parseReader(it).asJsonObject }
            require(offlineConfig.get("plugin").asString == "com.goodcontent.runtimetestsupport.fixture.OfflineClientMixinPlugin" &&
                offlineConfig.getAsJsonArray("client").map { it.asString } == listOf("OfflineUserApiMixin") &&
                !offlineConfig.has("mixins")) { "Unexpected offline fixture hooks" }
            for (mapping in listOf(refmap.getAsJsonObject("mappings"), refmap.getAsJsonObject("data").getAsJsonObject("searge"))) {
                require(mapping.getAsJsonObject("com/goodcontent/runtimetestsupport/mixin/fixture/OfflineUserApiMixin")
                    .get("createUserApiService").asString == "Lnet/minecraft/client/Minecraft;m_193585_(Lcom/mojang/authlib/yggdrasil/YggdrasilAuthenticationService;Lnet/minecraft/client/main/GameConfig;)Lcom/mojang/authlib/minecraft/UserApiService;") { "Offline launcher redirect is not mapped to the pinned user API method" }
            }
            jar.getInputStream(requireNotNull(jar.getEntry("com/goodcontent/runtimetestsupport/mixin/fixture/OfflineUserApiMixin.class"))).use { input ->
                val targets = mutableListOf<String>()
                val redirects = mutableListOf<String>()
                ClassReader(input).accept(object : ClassVisitor(Opcodes.ASM9) {
                    override fun visitMethod(access: Int, method: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? =
                            if (descriptor == "Lorg/spongepowered/asm/mixin/injection/Redirect;") object : AnnotationVisitor(Opcodes.ASM9) {
                                override fun visitArray(name: String?): AnnotationVisitor? = if (name == "method") object : AnnotationVisitor(Opcodes.ASM9) {
                                    override fun visit(name: String?, value: Any?) { redirects += value as String }
                                } else null
                                override fun visitAnnotation(name: String?, descriptor: String?): AnnotationVisitor? = if (name == "at") object : AnnotationVisitor(Opcodes.ASM9) {
                                    override fun visit(name: String?, value: Any?) { if (name == "target") targets += value as String }
                                } else null
                            } else null
                        override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                            require(opcode !in setOf(Opcodes.PUTFIELD, Opcodes.PUTSTATIC)) { "Offline adapter writes a field" }
                        }
                        override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                            require(!owner.startsWith("com/mojang/authlib/")) { "Offline adapter contacts authentication services" }
                            if (owner.startsWith("net/minecraft/")) require(name in setOf("getProfileId", "m_240411_", "getName", "m_92546_")) { "Offline adapter calls native action $owner.$name" }
                        }
                    }
                }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
                require(redirects == listOf("createUserApiService") && targets == listOf("Lcom/mojang/authlib/yggdrasil/YggdrasilAuthenticationService;createUserApiService(Ljava/lang/String;)Lcom/mojang/authlib/minecraft/UserApiService;")) { "Offline adapter escaped its one authentication call" }
            }
            jar.getInputStream(requireNotNull(jar.getEntry("com/goodcontent/runtimetestsupport/fixture/DedicatedOnboardingProbe.class"))).use { input ->
                var actions = 0
                ClassReader(input).accept(object : ClassVisitor(Opcodes.ASM9) {
                    override fun visitMethod(access: Int, method: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                            require(opcode !in setOf(Opcodes.PUTFIELD, Opcodes.PUTSTATIC) || owner == "com/goodcontent/runtimetestsupport/fixture/DedicatedOnboardingProbe") { "Onboarding driver writes external state" }
                        }
                        override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                            if (owner == "com/goodcontent/scoutyourspawn/client/ClientOnboardingActions") {
                                require(name == "submitSpawnOnly" && descriptor == "(Lnet/minecraft/client/Minecraft;)Z") { "Unexpected onboarding action" }; actions++
                            } else if (owner == "com/goodcontent/scoutyourspawn/client/ClassSelectionState") require(name.startsWith("get")) { "Onboarding driver writes selection state" }
                            if (owner.startsWith("net/minecraft/") || owner.startsWith("net/minecraftforge/"))
                                require((owner == "net/minecraft/client/multiplayer/ClientPacketListener" && name == "m_104910_" && descriptor == "()Lnet/minecraft/network/Connection;") ||
                                    (owner == "net/minecraft/network/Connection" && name in setOf("isConnected", "m_129536_") && descriptor == "()Z") ||
                                    (owner == "net/minecraft/client/player/LocalPlayer" && name in setOf("isAlive", "m_6084_") && descriptor == "()Z") ||
                                    name in setOf("getInstance", "m_91087_", "getConnection", "m_91403_", "hasSingleplayerServer", "m_91091_",
                                    "getUUID", "m_20148_", "getGameProfile", "m_36316_", "getUser", "m_91094_", "getAccessToken", "m_92547_",
                                    "hasChunk", "m_7232_", "chunkPosition", "m_146902_", "isSpectator", "m_5833_", "isCreative", "m_7500_",
                                    "getPlayerMode", "m_105295_", "dimension", "m_46472_", "location", "m_135782_")) { "Onboarding driver calls native action $owner.$name" }
                            require(name !in setOf("setGameMode", "m_143403_", "setPlayerMode", "m_105105_", "setSelected", "sendToServer", "setScreen")) { "Onboarding driver bypasses production onboarding" }
                        }
                    }
                }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
                require(actions == 1) { "Onboarding driver must submit exactly one production action" }
            }
            require(jar.entries().asSequence().filter { it.name.endsWith(".class") }.all { it.name.startsWith("com/goodcontent/runtimetestsupport/") }) { "Non-diagnostic class in support" }
        }
    }
}
if (!withTestSupport) gradle.taskGraph.whenReady {
    val nativeArtifacts = setOf(testSupportJar.get().path, verifyTestSupportIsolation.get().path,
        tasks.named("reobfTestSupportJar").get().path)
    if (allTasks.any { it.path in nativeArtifacts }) {
        throw GradleException("Native test support requires explicit -PwithTestSupport=true and the pinned providers")
    }
}
tasks.named("check") { if (withTestSupport) dependsOn(verifyTestSupportIsolation) }
tasks.withType<JavaCompile>().configureEach { options.release.set(17) }
tasks.test {
    useJUnitPlatform()
    inputs.dir("src/testSupport/java")
    inputs.dir("src/testSupport/resources")
}
