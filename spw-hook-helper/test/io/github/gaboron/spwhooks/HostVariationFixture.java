package io.github.gaboron.spwhooks;

import io.github.gaboron.spwhooks.audio.MixTargets;
import io.github.gaboron.spwhooks.compose.HostPlayerTarget;
import io.github.gaboron.spwhooks.compose.NativePlayerTarget;
import io.github.gaboron.spwhooks.lyrics.LyricsReloadTarget;
import io.github.gaboron.spwhooks.lyrics.NativeLyricsTarget;
import io.github.gaboron.spwhooks.navigation.DesktopDiscovery;
import io.github.gaboron.spwhooks.navigation.HostBytecodeIndex;
import io.github.gaboron.spwhooks.navigation.HostUiDiscovery;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;

/**
 * Offline host-variation suite using synthetic ASM-generated host JARs.
 * Validates obfuscation tolerance, rejection on ambiguity/missing targets,
 * classloader/dependency isolation, and multi-target single-pass scanning.
 */
final class HostVariationFixture {
    private static final String COMPOSER = "Landroidx/compose/runtime/Composer;";
    private static final String MODIFIER = "Landroidx/compose/ui/Modifier;";
    private static final String FN0 = "Lkotlin/jvm/functions/Function0;";
    private static final String FN2 = "Lkotlin/jvm/functions/Function2;";
    private static final String FN3 = "Lkotlin/jvm/functions/Function3;";
    private static final String LOCAL_DESC = "()Landroidx/compose/runtime/ProvidableCompositionLocal;";
    private static final String SHEET_STATE = "com/xuncorp/voxzen/ui/component/PlayerSheetState";

    private static final String LYRICS_DESC =
            "(Ljava/lang/Object;" + FN0 + FN0 + "Ljava/lang/Object;" + MODIFIER
                    + "Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;"
                    + COMPOSER + "II)V";

    static void check() throws Exception {
        Path root = Files.createTempDirectory("spw-host-variation-test-");
        try {
            checkEvents(root);
            checkSearchEvents(root);
            checkLyricsReloadVariations(root);
            checkLyricsVariations(root);
            checkMixVariations(root);
            checkHostPlayerVariations(root);
            checkNativePlayerVariations(root);
            checkNavigationAndDesktopHooks(root);
            checkAudioHooks(root);
            checkCombinedRealTargetsScan(root);
        } finally {
            deleteTree(root);
        }
    }

    private static void checkEvents(Path root) throws Exception {
        for (boolean duplicate : List.of(false, true)) {
            var jar = new SyntheticHostBuilder();
            jar.addClass(SpwHooks.CONTROLLER.replace('.', '/'), cw -> {
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "changeSingingEnabled$newModule", "(Z)V",
                        null, mv -> mv.visitInsn(Opcodes.RETURN));
                if (duplicate)
                    SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "changeSingingEnabled$another", "(Z)V",
                            null, mv -> mv.visitInsn(Opcodes.RETURN));
            });
            var entity = "com/xuncorp/voxzen/data/entity/Track";
            jar.addClass(entity, SyntheticHostBuilder::emitDefaultConstructor);
            var repository = "moved/store/Outer$Impl";
            jar.addClass(repository, cw -> {
                SyntheticHostBuilder.emitKotlinMetadataD2(cw, List.of("Lcom/xuncorp/voxzen/data/repo/TrackRepo;"));
                for (var name : duplicate ? List.of("save", "conflict") : List.of("save")) {
                    SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, name,
                            "([L" + entity + ";Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", null, mv -> {
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ARETURN);
                    });
                }
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "query",
                        "(Ljava/lang/String;ILkotlin/coroutines/Continuation;)Ljava/lang/Object;", null, mv -> {
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ARETURN);
                });
            });
            var file = jar.writeJar(root.resolve("events-" + duplicate + ".jar"));
            try (var loader = new URLClassLoader(new URL[]{file.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
                if (duplicate) {
                    for (var event : List.of(HostEvent.changeSingingEnabled, HostEvent.upsertTracks)) {
                        try {
                            event.resolve(loader);
                            throw new AssertionError("ambiguous " + event);
                        } catch (ReflectiveOperationException expected) {
                            if (!expected.getMessage().contains("found 2")) throw expected;
                        }
                    }
                } else if (!HostEvent.changeSingingEnabled.resolve(loader).getName().equals("changeSingingEnabled$newModule")
                        || !HostEvent.upsertTracks.resolve(loader).getName().equals("save")) {
                    throw new AssertionError("renamed events");
                }
                if (!HostEvent.searchTracks.resolve(loader).getName().equals("query"))
                    throw new AssertionError("sibling event");
            }
        }
    }

    private static void checkSearchEvents(Path root) throws Exception {
        String controller = SpwHooks.CONTROLLER.replace('.', '/');
        String mutableState = "androidx/compose/runtime/MutableState";
        String textFieldState = "androidx/compose/foundation/text/input/TextFieldState";
        String effectScope = "androidx/compose/runtime/DisposableEffectScope";
        String effectResult = "androidx/compose/runtime/DisposableEffectResult";
        Handle metafactory = new Handle(
                Opcodes.H_INVOKESTATIC,
                "java/lang/invoke/LambdaMetafactory",
                "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;",
                false);

        // 1. Legacy MutableState callback structure.
        var legacyJar = new SyntheticHostBuilder();
        legacyJar.addClass(controller, SyntheticHostBuilder::emitDefaultConstructor);
        legacyJar.addClass(mutableState, cw -> {});
        legacyJar.addClass(textFieldState, cw -> {});
        legacyJar.addClass(effectScope, cw -> {});
        legacyJar.addClass(effectResult, cw -> {});
        legacyJar.addClass("search/LegacyBar", cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "render", "()V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.component.ScreenSearchBar (ScreenSearchBar.kt:10)");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "setExpanded",
                    "(L" + mutableState + ";Z)V", null, mv -> mv.visitInsn(Opcodes.RETURN));
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "openCb",
                    "(L" + mutableState + ";)Lkotlin/Unit;", null, mv -> {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitInsn(Opcodes.ICONST_1);
                        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "search/LegacyBar", "setExpanded",
                                "(L" + mutableState + ";Z)V", false);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ARETURN);
                    });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "closeCb",
                    "(L" + textFieldState + ";L" + mutableState + ";)Lkotlin/Unit;", null, mv -> {
                        mv.visitVarInsn(Opcodes.ALOAD, 1);
                        mv.visitInsn(Opcodes.ICONST_0);
                        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "search/LegacyBar", "setExpanded",
                                "(L" + mutableState + ";Z)V", false);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ARETURN);
                    });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "effect",
                    "(L" + effectScope + ";)L" + effectResult + ";", null, mv -> {
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInvokeDynamicInsn("invoke", "(L" + mutableState + ";)" + FN0, metafactory,
                                Type.getMethodType("()Ljava/lang/Object;"),
                                new Handle(Opcodes.H_INVOKESTATIC, "search/LegacyBar", "openCb",
                                        "(L" + mutableState + ";)Lkotlin/Unit;", false),
                                Type.getMethodType("()Lkotlin/Unit;"));
                        mv.visitInsn(Opcodes.POP);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInvokeDynamicInsn("invoke", "(L" + textFieldState + ";L" + mutableState + ";)" + FN0,
                                metafactory,
                                Type.getMethodType("()Ljava/lang/Object;"),
                                new Handle(Opcodes.H_INVOKESTATIC, "search/LegacyBar", "closeCb",
                                        "(L" + textFieldState + ";L" + mutableState + ";)Lkotlin/Unit;", false),
                                Type.getMethodType("()Lkotlin/Unit;"));
                        mv.visitInsn(Opcodes.POP);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ARETURN);
                    });
        });
        try (var loader = new URLClassLoader(
                new URL[]{legacyJar.writeJar(root.resolve("search-legacy.jar")).toUri().toURL()},
                HostVariationFixture.class.getClassLoader())) {
            if (!"openCb".equals(HostEvent.openSearch.resolve(loader).getName())
                    || !"closeCb".equals(HostEvent.closeSearch.resolve(loader).getName())) {
                throw new AssertionError("legacy search events mismatch");
            }
        }

        // 2. State-holder structure (DisposableEffect delegates to state-holder open/close methods).
        var holderJar = new SyntheticHostBuilder();
        holderJar.addClass(controller, SyntheticHostBuilder::emitDefaultConstructor);
        holderJar.addClass(mutableState, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "setValue", "(Ljava/lang/Object;)V", null,
                    mv -> mv.visitInsn(Opcodes.RETURN));
        });
        holderJar.addClass(textFieldState, cw -> {});
        holderJar.addClass(effectScope, cw -> {});
        holderJar.addClass(effectResult, cw -> {});
        holderJar.addClass("search/StateHolder", cw -> {
            SyntheticHostBuilder.emitDefaultConstructor(cw);
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE, "setFlag", "(Z)V", null, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, mutableState, "setValue", "(Ljava/lang/Object;)V", true);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "openBar", "()V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "search/StateHolder", "setFlag", "(Z)V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "closeBar", "(L" + textFieldState + ";)V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "search/StateHolder", "setFlag", "(Z)V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });
        holderJar.addClass("search/HolderBar", cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "render", "()V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.component.ScreenSearchBar (ScreenSearchBar.kt:153)");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "openDelegate",
                    "(Lsearch/StateHolder;)Lkotlin/Unit;", null, mv -> {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "search/StateHolder", "openBar", "()V", false);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ARETURN);
                    });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "closeDelegate",
                    "(Lsearch/StateHolder;L" + textFieldState + ";)Lkotlin/Unit;", null, mv -> {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitVarInsn(Opcodes.ALOAD, 1);
                        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "search/StateHolder", "closeBar",
                                "(L" + textFieldState + ";)V", false);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ARETURN);
                    });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "effect",
                    "(Lsearch/StateHolder;L" + textFieldState + ";L" + effectScope + ";)L" + effectResult + ";", null, mv -> {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitInvokeDynamicInsn("invoke", "(Lsearch/StateHolder;)" + FN0, metafactory,
                                Type.getMethodType("()Ljava/lang/Object;"),
                                new Handle(Opcodes.H_INVOKESTATIC, "search/HolderBar", "openDelegate",
                                        "(Lsearch/StateHolder;)Lkotlin/Unit;", false),
                                Type.getMethodType("()Lkotlin/Unit;"));
                        mv.visitInsn(Opcodes.POP);
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitVarInsn(Opcodes.ALOAD, 1);
                        mv.visitInvokeDynamicInsn("invoke", "(Lsearch/StateHolder;L" + textFieldState + ";)" + FN0,
                                metafactory,
                                Type.getMethodType("()Ljava/lang/Object;"),
                                new Handle(Opcodes.H_INVOKESTATIC, "search/HolderBar", "closeDelegate",
                                        "(Lsearch/StateHolder;L" + textFieldState + ";)Lkotlin/Unit;", false),
                                Type.getMethodType("()Lkotlin/Unit;"));
                        mv.visitInsn(Opcodes.POP);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ARETURN);
                    });
        });
        try (var loader = new URLClassLoader(
                new URL[]{holderJar.writeJar(root.resolve("search-holder.jar")).toUri().toURL()},
                HostVariationFixture.class.getClassLoader())) {
            var open = HostEvent.openSearch.resolve(loader);
            var close = HostEvent.closeSearch.resolve(loader);
            if (!"search.StateHolder".equals(open.getDeclaringClass().getName()) || !"openBar".equals(open.getName())
                    || !"search.StateHolder".equals(close.getDeclaringClass().getName()) || !"closeBar".equals(close.getName())) {
                throw new AssertionError("state-holder search events mismatch: " + open + " / " + close);
            }
        }
    }

    private static void checkLyricsReloadVariations(Path root) throws Exception {
        String media = SpwHooks.MEDIA.replace('.', '/');
        String loaderClass = "com/xuncorp/voxzen/service/PlaybackLyricsLoader";
        for (boolean viaDefaultBridge : List.of(false, true)) {
            var jar = new SyntheticHostBuilder();
            jar.addClass(media, cw -> {
                cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "id", "Ljava/lang/String;", null, null).visitEnd();
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "getId", "()Ljava/lang/String;", null, mv -> {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitFieldInsn(Opcodes.GETFIELD, media, "id", "Ljava/lang/String;");
                    mv.visitInsn(Opcodes.ARETURN);
                });
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, mv -> {
                    mv.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
                    mv.visitInsn(Opcodes.DUP);
                    mv.visitLdcInsn("Media(id=");
                    mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", false);
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitFieldInsn(Opcodes.GETFIELD, media, "id", "Ljava/lang/String;");
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                            "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
                    mv.visitInsn(Opcodes.ARETURN);
                });
            });
            jar.addClass(loaderClass, cw -> {
                cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "lock", "Ljava/lang/Object;", null, null).visitEnd();
                cw.visitField(Opcodes.ACC_PRIVATE, "generation", "J", null, null).visitEnd();
                cw.visitField(Opcodes.ACC_PRIVATE, "displayRevision", "J", null, null).visitEnd();
                SyntheticHostBuilder.emitDefaultConstructor(cw);
                // Distractor method incrementing displayRevision.
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "refreshDisplay", "()V", null, mv -> {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitInsn(Opcodes.DUP);
                    mv.visitFieldInsn(Opcodes.GETFIELD, loaderClass, "displayRevision", "J");
                    mv.visitInsn(Opcodes.LCONST_1);
                    mv.visitInsn(Opcodes.LADD);
                    mv.visitFieldInsn(Opcodes.PUTFIELD, loaderClass, "displayRevision", "J");
                    mv.visitInsn(Opcodes.RETURN);
                });
                if (viaDefaultBridge) {
                    SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE, "startLoad", "(Ljava/lang/Object;)V", null, mv -> {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitInsn(Opcodes.DUP);
                        mv.visitFieldInsn(Opcodes.GETFIELD, loaderClass, "generation", "J");
                        mv.visitInsn(Opcodes.LCONST_1);
                        mv.visitInsn(Opcodes.LADD);
                        mv.visitFieldInsn(Opcodes.PUTFIELD, loaderClass, "generation", "J");
                        mv.visitInsn(Opcodes.RETURN);
                    });
                    SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, "startLoad$default",
                            "(L" + loaderClass + ";Ljava/lang/Object;ILjava/lang/Object;)V", null, mv -> {
                                mv.visitVarInsn(Opcodes.ALOAD, 0);
                                mv.visitVarInsn(Opcodes.ALOAD, 1);
                                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, loaderClass, "startLoad",
                                        "(Ljava/lang/Object;)V", false);
                                mv.visitInsn(Opcodes.RETURN);
                            });
                } else {
                    SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PRIVATE, "startLoad", "()V", null, mv -> {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitInsn(Opcodes.DUP);
                        mv.visitFieldInsn(Opcodes.GETFIELD, loaderClass, "generation", "J");
                        mv.visitInsn(Opcodes.LCONST_1);
                        mv.visitInsn(Opcodes.LADD);
                        mv.visitFieldInsn(Opcodes.PUTFIELD, loaderClass, "generation", "J");
                        mv.visitInsn(Opcodes.RETURN);
                    });
                }
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "reload", "(Ljava/lang/String;)V", null, mv -> {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitFieldInsn(Opcodes.GETFIELD, loaderClass, "lock", "Ljava/lang/Object;");
                    mv.visitInsn(Opcodes.DUP);
                    mv.visitVarInsn(Opcodes.ASTORE, 2);
                    mv.visitInsn(Opcodes.MONITORENTER);
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, media, "getId", "()Ljava/lang/String;", false);
                    mv.visitInsn(Opcodes.POP);
                    if (viaDefaultBridge) {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ICONST_1);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitMethodInsn(Opcodes.INVOKESTATIC, loaderClass, "startLoad$default",
                                "(L" + loaderClass + ";Ljava/lang/Object;ILjava/lang/Object;)V", false);
                    } else {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, loaderClass, "startLoad", "()V", false);
                    }
                    mv.visitVarInsn(Opcodes.ALOAD, 2);
                    mv.visitInsn(Opcodes.MONITOREXIT);
                    mv.visitInsn(Opcodes.RETURN);
                });
            });
            try (var loader = new URLClassLoader(
                    new URL[]{jar.writeJar(root.resolve("lyrics-reload-" + viaDefaultBridge + ".jar")).toUri().toURL()},
                    HostVariationFixture.class.getClassLoader())) {
                var target = new LyricsReloadTarget(loader.loadClass(loaderClass.replace('/', '.')));
                if (!"reload".equals(target.getReload().getName())
                        || !"lock".equals(target.getLock().getName())
                        || !"generation".equals(target.getGeneration().getName())) {
                    throw new AssertionError("LyricsReloadTarget mismatch (bridge=" + viaDefaultBridge + ")");
                }
            }
        }
    }

    // --- 1. NativeLyricsTarget ---

    private static void checkLyricsVariations(Path root) throws Exception {
        // Valid obfuscated names + reordered methods + noise classes.
        var validBuilder = new SyntheticHostBuilder().addNoiseClasses("o/noise", 8);
        addLyricsClasses(validBuilder, "o/LyrPl", "o/LyrCt", "k", 1, Opcodes.ICONST_0,
                List.of("LContainer;", "onLineTime", "onTime", "onClick"));
        Path validJar = validBuilder.writeJar(root.resolve("lyrics-valid.jar"));
        Path cacheFile = root.resolve("lyrics-cache").resolve("hook-points.properties");

        var cold = NativeLyricsTarget.Companion.discover(validJar.toFile(), HookPointCache.at(cacheFile));
        if (!"o.LyrCt".equals(cold.getOwner()) || !"k".equals(cold.getMethod())
                || !"o.LyrPl".equals(cold.getCaller()) || cold.getParameters().size() != 10) {
            throw new AssertionError("unexpected lyrics target: " + cold);
        }
        // Warm hit on fresh cache instance.
        var warmScan = HostArchiveScan.create(validJar.toFile(), HookPointCache.at(cacheFile));
        var wk = warmScan.add(NativeLyricsTarget.scanTarget());
        var warmRes = warmScan.execute();
        if (warmRes.scannedArchive() || !warmRes.wasCached(wk) || !cold.equals(warmRes.getOrThrow(wk))) {
            throw new AssertionError("lyrics warm cache failed");
        }

        // Missing call site -> reject.
        var missingBuilder = new SyntheticHostBuilder();
        addLyricsClasses(missingBuilder, "o/Pl", "o/Ct", "k", 0, Opcodes.ICONST_0,
                List.of("LContainer;", "onLineTime", "onTime", "onClick"));
        expectFails(() -> NativeLyricsTarget.Companion.discover(missingBuilder.writeJar(root.resolve("lyrics-missing.jar")).toFile()),
                "lyrics missing call site");

        // Duplicate/ambiguous call sites -> reject.
        var dupBuilder = new SyntheticHostBuilder();
        addLyricsClasses(dupBuilder, "o/Pl", "o/Ct", "k", 2, Opcodes.ICONST_0,
                List.of("LContainer;", "onLineTime", "onTime", "onClick"));
        expectFails(() -> NativeLyricsTarget.Companion.discover(dupBuilder.writeJar(root.resolve("lyrics-dup.jar")).toFile()),
                "lyrics duplicate call sites");

        // Omitted default parameter (non-zero default mask) -> reject.
        var maskBuilder = new SyntheticHostBuilder();
        addLyricsClasses(maskBuilder, "o/Pl", "o/Ct", "k", 1, Opcodes.ICONST_1,
                List.of("LContainer;", "onLineTime", "onTime", "onClick"));
        expectFails(() -> NativeLyricsTarget.Companion.discover(maskBuilder.writeJar(root.resolve("lyrics-mask.jar")).toFile()),
                "lyrics non-zero default mask");

        // Swapped onLineTime / onTime order -> reject.
        var orderBuilder = new SyntheticHostBuilder();
        addLyricsClasses(orderBuilder, "o/Pl", "o/Ct", "k", 1, Opcodes.ICONST_0,
                List.of("LContainer;", "onTime", "onLineTime", "onClick"));
        expectFails(() -> NativeLyricsTarget.Companion.discover(orderBuilder.writeJar(root.resolve("lyrics-order.jar")).toFile()),
                "lyrics metadata clock order");

        // Missing ASM dependency in isolated ClassLoader -> LinkageError isolated in HostArchiveScan.
        var noAsmScan = HostArchiveScan.create(validJar.toFile());
        var okKey = noAsmScan.add(new HostArchiveScan.Target<String>() {
            @Override public String pointId() { return null; }
            @Override public List<String> markers() { return List.of("PlayerLyrics.kt:"); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) { return null; }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return new HostArchiveScan.Collector<>() {
                    String found;
                    @Override public void accept(String e, byte[] b, String p) { found = e; }
                    @Override public String finish(JarFile jar, HookPointCache c, HookPointCache.HostIdentity id) { return found; }
                };
            }
        });
        var missingAsmKey = noAsmScan.add(new HostArchiveScan.Target<String>() {
            @Override public String pointId() { return null; }
            @Override public List<String> markers() { return List.of("PlayerLyrics.kt:"); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) { return null; }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                // Simulate a target whose collector cannot link org.objectweb.asm.ClassReader.
                var noAsmLoader = new ClassLoader(HostVariationFixture.class.getClassLoader()) {
                    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                        if (name.startsWith("org.objectweb.asm.")) {
                            throw new ClassNotFoundException(name);
                        }
                        return super.loadClass(name, resolve);
                    }
                };
                try {
                    noAsmLoader.loadClass("org.objectweb.asm.ClassReader");
                    throw new AssertionError("expected missing ASM");
                } catch (ClassNotFoundException missing) {
                    throw new NoClassDefFoundError(missing.getMessage());
                }
            }
        });
        var noAsmRes = noAsmScan.execute();
        if (!noAsmRes.isSuccess(okKey) || !"o/LyrPl.class".equals(noAsmRes.getOrThrow(okKey))) {
            throw new AssertionError("non-ASM sibling failed when ASM target lacked dependency");
        }
        if (noAsmRes.isSuccess(missingAsmKey) || !(noAsmRes.failure(missingAsmKey) instanceof NoClassDefFoundError)) {
            throw new AssertionError("missing ASM dependency was not isolated as NoClassDefFoundError");
        }
    }

    private static void addLyricsClasses(
            SyntheticHostBuilder builder, String playerInternal, String containerInternal, String methodName,
            int callCount, int defaultMaskOpcode, List<String> containerMetadataD2) {
        builder.addClass(containerInternal, cw -> {
            SyntheticHostBuilder.emitKotlinMetadataD2(cw, containerMetadataD2);
            // Extra unrelated overload to verify signature filtering.
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, methodName, "()V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.spc.lyrics.component.LyricsContainer (LyricsContrainer.kt:1)");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, methodName, LYRICS_DESC, null, mv -> {
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(playerInternal, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "render", "()V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.player.component.lyrics.PlayerLyrics (PlayerLyrics.kt:12)");
                mv.visitInsn(Opcodes.POP);
                for (int c = 0; c < callCount; c++) {
                    for (int i = 0; i < 11; i++) mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ICONST_0);
                    mv.visitInsn(defaultMaskOpcode);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, containerInternal, methodName, LYRICS_DESC, false);
                }
                mv.visitInsn(Opcodes.RETURN);
            });
        });
    }

    // --- 2. MixTargets ---

    private static void checkMixVariations(Path root) throws Exception {
        var validBuilder = new SyntheticHostBuilder().addNoiseClasses("m/noise", 6);
        addMixClasses(validBuilder, "m/ObCtrl", "m/ObEng", "m/ObPrep", "m/ObAct", "m/ObHandoff", "m/ObStream", 2, false);
        Path validJar = validBuilder.writeJar(root.resolve("mix-valid.jar"));
        Path cacheFile = root.resolve("mix-cache").resolve("hook-points.properties");

        try (var loader = new URLClassLoader(new URL[]{validJar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            var cold = MixTargets.INSTANCE.resolve(validJar.toFile(), loader, HookPointCache.at(cacheFile));
            if (!"m.ObCtrl".equals(cold.getController().getName())
                    || !"getOut".equals(cold.getPreparedOutgoing().getName())
                    || !"getIn".equals(cold.getPreparedIncoming().getName())
                    || !"getDur".equals(cold.getDuration().getName())
                    || !"getStreamB".equals(cold.getIncomingStream().getName())
                    || !"mPos".equals(cold.getPosition().getName())
                    || !"mPlay".equals(cold.getPlaying().getName())) {
                throw new AssertionError("unexpected mix target: " + cold);
            }
            // Warm hit.
            var warmScan = HostArchiveScan.create(validJar.toFile(), HookPointCache.at(cacheFile));
            var wk = warmScan.add(MixTargets.scanTarget(loader));
            var warmRes = warmScan.execute();
            if (warmRes.scannedArchive() || !warmRes.wasCached(wk)
                    || !cold.getController().equals(warmRes.getOrThrow(wk).getController())) {
                throw new AssertionError("mix warm cache failed");
            }
        }

        // Different classloader missing host classes -> ClassNotFoundException.
        try (var emptyLoader = new URLClassLoader(new URL[0], HostVariationFixture.class.getClassLoader())) {
            expectFails(() -> MixTargets.INSTANCE.resolve(validJar.toFile(), emptyLoader), "mix missing classloader");
        }

        // Extra PiscesMediaItem field in PreparedAutomix (3 instead of 2) -> reject.
        var badFieldsBuilder = new SyntheticHostBuilder();
        addMixClasses(badFieldsBuilder, "m/Ctrl", "m/Eng", "m/Prep", "m/Act", "m/Handoff", "m/Stream", 3, false);
        Path badFieldsJar = badFieldsBuilder.writeJar(root.resolve("mix-bad-fields.jar"));
        try (var loader = new URLClassLoader(new URL[]{badFieldsJar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            expectFails(() -> MixTargets.INSTANCE.resolve(badFieldsJar.toFile(), loader), "mix extra media field");
        }

        // Duplicate AutomixController -> reject.
        var dupCtrlBuilder = new SyntheticHostBuilder();
        addMixClasses(dupCtrlBuilder, "m/Ctrl", "m/Eng", "m/Prep", "m/Act", "m/Handoff", "m/Stream", 2, true);
        Path dupCtrlJar = dupCtrlBuilder.writeJar(root.resolve("mix-dup-ctrl.jar"));
        try (var loader = new URLClassLoader(new URL[]{dupCtrlJar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            expectFails(() -> MixTargets.INSTANCE.resolve(dupCtrlJar.toFile(), loader), "mix duplicate controller");
        }
    }

    private static void addMixClasses(
            SyntheticHostBuilder builder, String ctrl, String eng, String prep, String act,
            String handoffItf, String streamType, int prepMediaCount, boolean duplicateController) {
        String player = "com/xuncorp/pisces/PiscesPlayer";
        String media = "com/xuncorp/pisces/PiscesMediaItem";
        String service = "com/xuncorp/voxzen/service/PlaybackService";

        builder.addClass(player, cw -> {
            SyntheticHostBuilder.emitDefaultConstructor(cw);
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "mPos", "()J", null, mv -> {
                mv.visitInsn(Opcodes.LCONST_0);
                mv.visitInsn(Opcodes.LRETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "mPlay", "()Z", null, mv -> {
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
            });
            // Extra overloads to confirm descriptor disambiguation.
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "other", "(I)J", null, mv -> {
                mv.visitInsn(Opcodes.LCONST_0);
                mv.visitInsn(Opcodes.LRETURN);
            });
        });

        builder.addClass(media, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, mv -> {
                mv.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
                mv.visitInsn(Opcodes.DUP);
                mv.visitLdcInsn("Media(id=");
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", false);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, media, "fId", "Ljava/lang/String;");
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
                mv.visitInsn(Opcodes.ARETURN);
            });
            SyntheticHostBuilder.emitFieldAndGetter(cw, media, "fId", "Ljava/lang/String;", "getId");
            SyntheticHostBuilder.emitFieldAndGetter(cw, media, "fTitle", "Ljava/lang/String;", "getTitle");
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;Ljava/lang/String;)V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitFieldInsn(Opcodes.PUTFIELD, media, "fId", "Ljava/lang/String;");
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 2);
                mv.visitFieldInsn(Opcodes.PUTFIELD, media, "fTitle", "Ljava/lang/String;");
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(service, cw -> {
            SyntheticHostBuilder.emitDefaultConstructor(cw);
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "renamedClock", "(L" + service + ";)J", null, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, player, "mPos", "()J", false);
                mv.visitInsn(Opcodes.LRETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "applyPlaying", "(L" + player + ";)V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, player, "mPlay", "()Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(streamType, SyntheticHostBuilder::emitDefaultConstructor);

        builder.addInterface(handoffItf, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getStreamA", "()L" + streamType + ";", null, null);
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getStreamB", "()L" + streamType + ";", null, null);
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getSharedLong", "()J", null, null);
        });

        builder.addClass(prep, cw -> {
            SyntheticHostBuilder.emitKotlinMetadataD2(cw, List.of(
                    "Lcom/xuncorp/pisces/automix/PreparedAutomix;",
                    "outgoingItem", "incomingItem", "transitionDurationMs"));
            String mDesc = "L" + media + ";";
            // Reordered fields: duration first, then outgoing, incoming, optional extra.
            SyntheticHostBuilder.emitFieldAndGetter(cw, prep, "fShared", "J", "getSharedLong");
            SyntheticHostBuilder.emitFieldAndGetter(cw, prep, "fDur", "J", "getDur");
            SyntheticHostBuilder.emitFieldAndGetter(cw, prep, "fOut", mDesc, "getOut");
            SyntheticHostBuilder.emitFieldAndGetter(cw, prep, "fIn", mDesc, "getIn");
            if (prepMediaCount > 2) {
                SyntheticHostBuilder.emitFieldAndGetter(cw, prep, "fExtra", mDesc, "getExtra");
            }
            String ctorDesc = "(" + mDesc.repeat(prepMediaCount) + "JJ)V";
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "<init>", ctorDesc, null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 2);
                mv.visitFieldInsn(Opcodes.PUTFIELD, prep, "fIn", mDesc);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitFieldInsn(Opcodes.PUTFIELD, prep, "fOut", mDesc);
                if (prepMediaCount > 2) {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitVarInsn(Opcodes.ALOAD, 3);
                    mv.visitFieldInsn(Opcodes.PUTFIELD, prep, "fExtra", mDesc);
                }
                int longSlot = 1 + prepMediaCount;
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.LLOAD, longSlot);
                mv.visitFieldInsn(Opcodes.PUTFIELD, prep, "fShared", "J");
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.LLOAD, longSlot + 2);
                mv.visitFieldInsn(Opcodes.PUTFIELD, prep, "fDur", "J");
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(act, "java/lang/Object", new String[]{handoffItf}, cw -> {
            SyntheticHostBuilder.emitKotlinMetadataD2(cw, List.of(
                    "Lcom/xuncorp/pisces/automix/ActiveAutomix;",
                    "outgoingStream", "incomingStream", "loadedNotified"));
            String sDesc = "L" + streamType + ";";
            SyntheticHostBuilder.emitFieldAndGetter(cw, act, "fA", sDesc, "getStreamA");
            SyntheticHostBuilder.emitFieldAndGetter(cw, act, "fB", sDesc, "getStreamB");
            SyntheticHostBuilder.emitFieldAndGetter(cw, act, "fL", "J", "getSharedLong");
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "<init>", "(" + sDesc + sDesc + "J)V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitFieldInsn(Opcodes.PUTFIELD, act, "fA", sDesc);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 2);
                mv.visitFieldInsn(Opcodes.PUTFIELD, act, "fB", sDesc);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.LLOAD, 3);
                mv.visitFieldInsn(Opcodes.PUTFIELD, act, "fL", "J");
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(eng, cw -> {
            SyntheticHostBuilder.emitKotlinMetadataD2(cw, List.of(
                    "Lcom/xuncorp/pisces/automix/AutomixExecutionEngine;",
                    "onPresentationHandoff"));
            SyntheticHostBuilder.emitDefaultConstructor(cw);
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "runMix",
                    "(L" + prep + ";Ljava/lang/Object;F" + FN0 + FN0 + ")V", null, mv -> mv.visitInsn(Opcodes.RETURN));
        });

        emitControllerClass(builder, ctrl, player, prep, act);
        if (duplicateController) {
            emitControllerClass(builder, ctrl + "Dup", player, prep, act);
        }
    }

    private static void emitControllerClass(
            SyntheticHostBuilder builder, String ctrl, String player, String prep, String act) {
        builder.addClass(ctrl, cw -> {
            SyntheticHostBuilder.emitKotlinMetadataD2(cw, List.of(
                    "Lcom/xuncorp/pisces/automix/AutomixController;",
                    "notifyAutomixLoaded", "finishActiveAutomix", "cancelAutomix"));
            SyntheticHostBuilder.emitDefaultConstructor(cw);
            cw.visitField(Opcodes.ACC_PRIVATE, "fp", "L" + player + ";", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "fPrep", "L" + prep + ";", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "fAct", "L" + act + ";", null, null).visitEnd();

            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "h1", "(L" + act + ";)V", null, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/concurrent/atomic/AtomicBoolean", "compareAndSet", "(ZZ)Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "f1", "(L" + act + ";)V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitFieldInsn(Opcodes.PUTFIELD, ctrl, "fAct", "L" + act + ";");
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "c1", "(Z)V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitFieldInsn(Opcodes.PUTFIELD, ctrl, "fPrep", "L" + prep + ";");
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitFieldInsn(Opcodes.PUTFIELD, ctrl, "fAct", "L" + act + ";");
                mv.visitInsn(Opcodes.RETURN);
            });
        });
    }

    // --- 3. HostPlayerTarget ---

    private static void checkHostPlayerVariations(Path root) throws Exception {
        var validBuilder = new SyntheticHostBuilder().addNoiseClasses("hp/noise", 5);
        addHostPlayerClasses(validBuilder, "hp/ObSurf", "hp/ObCaller", "hp/ObLocal", false);
        Path validJar = validBuilder.writeJar(root.resolve("host-player-valid.jar"));
        Path cacheFile = root.resolve("host-player-cache").resolve("hook-points.properties");

        var cold = HostPlayerTarget.discover(validJar, HookPointCache.at(cacheFile));
        if (!"hp/ObSurf".equals(cold.composition().owner()) || !"hp/ObCaller".equals(cold.caller())
                || !"hp/ObLocal".equals(cold.sheetLocal().owner()) || !"isExp".equals(cold.expanded().name())) {
            throw new AssertionError("unexpected HostPlayerTarget: " + cold);
        }
        var warm = HostPlayerTarget.discover(validJar, HookPointCache.at(cacheFile));
        if (!cold.equals(warm)) throw new AssertionError("HostPlayerTarget warm mismatch");

        // Duplicate surface -> reject.
        var dupBuilder = new SyntheticHostBuilder();
        addHostPlayerClasses(dupBuilder, "hp/ObSurf", "hp/ObCaller", "hp/ObLocal", true);
        expectFails(() -> HostPlayerTarget.discover(dupBuilder.writeJar(root.resolve("host-player-dup.jar"))),
                "HostPlayerTarget duplicate surface");
    }

    private static void addHostPlayerClasses(
            SyntheticHostBuilder builder, String surfOwner, String callerOwner, String localOwner, boolean duplicateSurface) {
        String sheetLocalSig = "()Landroidx/compose/runtime/ProvidableCompositionLocal<L" + SHEET_STATE + ";>;";
        builder.addClass(localOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getLocal", LOCAL_DESC, sheetLocalSig, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            });
        });
        builder.addClass(surfOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "surfRoot", "(" + COMPOSER + "I)V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.main.surface.MainSurface (MainSurface.kt:10)");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
            if (duplicateSurface) {
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "surfRoot2", "(" + COMPOSER + "I)V", null, mv -> {
                    mv.visitLdcInsn("com.xuncorp.voxzen.ui.main.surface.MainSurface (MainSurface.kt:20)");
                    mv.visitInsn(Opcodes.POP);
                    mv.visitInsn(Opcodes.RETURN);
                });
            }
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "surfContent", "(" + COMPOSER + "I)V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.main.surface.MainSurfaceContent (MainSurface.kt:30)");
                mv.visitInsn(Opcodes.POP);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, localOwner, "getLocal", LOCAL_DESC, false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SHEET_STATE, "isExp", "()Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
        });
        builder.addClass(callerOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "mount", "(" + COMPOSER + "I)V", null, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, surfOwner, "surfRoot", "(" + COMPOSER + "I)V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });
    }

    // --- 4. NativePlayerTarget ---

    private static void checkNativePlayerVariations(Path root) throws Exception {
        var validBuilder = new SyntheticHostBuilder().addNoiseClasses("np/noise", 8);
        addNativePlayerClasses(validBuilder, "np/ObPage", "np/ObSurf", "np/ObTheme", "np/ObCover", "np/ObMini",
                "np/ObMode", "np/ObBottom", Opcodes.ICONST_0, false);
        Path validJar = validBuilder.writeJar(root.resolve("native-player-valid.jar"));
        Path cacheFile = root.resolve("native-player-cache").resolve("hook-points.properties");

        var cold = NativePlayerTarget.Companion.discover(validJar.toFile(), HookPointCache.at(cacheFile));
        if (!"np/ObPage".equals(cold.getPage().getOwner()) || !"np/ObSurf".equals(cold.getCaller())
                || !"np/ObTheme".equals(cold.getTheme().getOwner())
                || !"progress".equals(cold.getSheetProgress().getName())) {
            throw new AssertionError("unexpected NativePlayerTarget: " + cold);
        }
        var warmScan = HostArchiveScan.create(validJar.toFile(), HookPointCache.at(cacheFile));
        var wk = warmScan.add(NativePlayerTarget.scanTarget());
        var warmRes = warmScan.execute();
        if (warmRes.scannedArchive() || !warmRes.wasCached(wk) || !cold.equals(warmRes.getOrThrow(wk))) {
            throw new AssertionError("NativePlayerTarget warm cache failed");
        }

        // Non-zero default mask on PlayerScreen call -> reject.
        var badMaskBuilder = new SyntheticHostBuilder();
        addNativePlayerClasses(badMaskBuilder, "np/ObPage", "np/ObSurf", "np/ObTheme", "np/ObCover", "np/ObMini",
                "np/ObMode", "np/ObBottom", Opcodes.ICONST_2, false);
        expectFails(() -> NativePlayerTarget.Companion.discover(badMaskBuilder.writeJar(root.resolve("native-player-mask.jar")).toFile()),
                "NativePlayerTarget non-zero default mask");

        // Ambiguous PlayerScreen call sites -> reject.
        var dupCallBuilder = new SyntheticHostBuilder();
        addNativePlayerClasses(dupCallBuilder, "np/ObPage", "np/ObSurf", "np/ObTheme", "np/ObCover", "np/ObMini",
                "np/ObMode", "np/ObBottom", Opcodes.ICONST_0, true);
        expectFails(() -> NativePlayerTarget.Companion.discover(dupCallBuilder.writeJar(root.resolve("native-player-dup.jar")).toFile()),
                "NativePlayerTarget duplicate call site");
    }

    private static void addNativePlayerClasses(
            SyntheticHostBuilder builder, String pageOwner, String surfOwner, String themeOwner,
            String coverOwner, String miniOwner, String modeOwner, String bottomOwner,
            int pageDefaultMaskOpcode, boolean duplicatePageCall) {
        String pageDesc = "(" + FN0 + "ZLjava/lang/Object;" + MODIFIER + COMPOSER + "II)V";
        String themeDesc = "(Z" + FN2 + COMPOSER + "I)V";
        String glassDesc = "(Ljava/lang/Object;ZLjava/lang/Object;" + FN2 + COMPOSER + "I)V";
        String coverDesc = "(ZZ" + COMPOSER + "II)V";
        String coverSlotDesc = "(" + FN0 + "ZZZ" + MODIFIER + COMPOSER + "II)V";
        String miniDesc = "(" + FN0 + MODIFIER + "JLjava/lang/Object;Ljava/lang/Object;" + COMPOSER + "II)V";

        builder.addClass(themeOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "theme", themeDesc, null, mv -> {
                mv.visitLdcInsn("com.moriafly.salt.ui.ChangeSaltThemeIsDark (SaltTheme.kt:1)");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(modeOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "isGlass", "()Z", null, mv -> {
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitInsn(Opcodes.IRETURN);
            });
        });

        builder.addClass(bottomOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "progress", "()F", null, mv -> {
                mv.visitInsn(Opcodes.FCONST_0);
                mv.visitInsn(Opcodes.FRETURN);
            });
        });

        builder.addClass(SHEET_STATE, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "getBottom", "()L" + bottomOwner + ";", null, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "isExp", "()Z", null, mv -> {
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
            });
        });

        builder.addClass(pageOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "p", pageDesc, null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.player.PlayerScreen (PlayerScreen.kt:1)");
                mv.visitInsn(Opcodes.POP);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, surfOwner, "getLocal", LOCAL_DESC, false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, themeOwner, "theme", themeDesc, false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(coverOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "cov", coverDesc, null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.player.FloatPlaybackCover (FloatPlaybackCover.kt:1)");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, coverOwner, "covSlot", coverSlotDesc, false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(miniOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "mini", miniDesc, null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.player.mini.MiniPlayer (MiniPlayerContent.kt:1)");
                mv.visitInsn(Opcodes.POP);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, surfOwner, "getLocal", LOCAL_DESC, false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SHEET_STATE, "isExp", "()Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, themeOwner, "theme", themeDesc, false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(surfOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getLocal", LOCAL_DESC, null, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "sheetContent", "(" + COMPOSER + "I)V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.main.surface.PlayerSheetContent (MainSurface.kt:10)");
                mv.visitInsn(Opcodes.POP);
                for (int c = 0; c < (duplicatePageCall ? 2 : 1); c++) {
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ICONST_0);
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ICONST_0);
                    mv.visitInsn(pageDefaultMaskOpcode);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, pageOwner, "p", pageDesc, false);
                }
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "surfaceContent", "(L" + modeOwner + ";" + COMPOSER + "I)V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.main.surface.MainSurfaceContent (MainSurface.kt:20)");
                mv.visitInsn(Opcodes.POP);
                mv.visitLdcInsn("MainSurfaceContent.glass");
                mv.visitInsn(Opcodes.POP);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, modeOwner, "isGlass", "()Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, surfOwner, "glass", glassDesc, false);

                mv.visitMethodInsn(Opcodes.INVOKESTATIC, surfOwner, "getLocal", LOCAL_DESC, false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SHEET_STATE, "isExp", "()Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SHEET_STATE, "getBottom", "()L" + bottomOwner + ";", false);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, bottomOwner, "progress", "()F", false);
                mv.visitInsn(Opcodes.POP);

                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.LCONST_0);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, miniOwner, "mini", miniDesc, false);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "glass", glassDesc, null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.main.surface.PlayerSurfaceGlass (MainSurface.kt:40)");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "scaffold", "(" + COMPOSER + "I)V", null, mv -> {
                mv.visitLdcInsn("com.xuncorp.voxzen.ui.main.surface.PlayerBottomSheet (MainSurface.kt:60)");
                mv.visitInsn(Opcodes.POP);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "androidx/compose/foundation/layout/BoxKt", "Box", "()V", false);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/moriafly/salt/ui/BottomSheetScaffoldKt",
                        "BottomSheetScaffold-abc", "(" + COMPOSER + "II)V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });
    }

    // --- 5. HostUiDiscovery & DesktopHooks ---

    private static void checkNavigationAndDesktopHooks(Path root) throws Exception {
        checkControlCalls(root);
        // HostUiDiscovery on synthetic bytecode index.
        var uiBuilder = new SyntheticHostBuilder().addNoiseClasses("ui/noise", 4);
        addHostUiClasses(uiBuilder, "ui/ObNavPage", "ui/ObNavCaller", "ui/ObNavCtrl", "ui/ObCap", "ui/ObCapCaller", false);
        Path uiJar = uiBuilder.writeJar(root.resolve("ui-valid.jar"));
        var targets = HostUiDiscovery.discover(HostBytecodeIndex.read(uiJar));
        if (!"ui/ObNavPage".equals(targets.page().target().owner())
                || !"ui/ObNavCaller".equals(targets.page().caller())
                || !"ui/ObNavCtrl".equals(targets.back().owner())
                || !"doCollapse".equals(targets.collapsePlayer().name())) {
            throw new AssertionError("unexpected HostUiDiscovery targets: " + targets);
        }

        // Ambiguous navigation root -> reject.
        var dupUiBuilder = new SyntheticHostBuilder();
        addHostUiClasses(dupUiBuilder, "ui/ObNavPage", "ui/ObNavCaller", "ui/ObNavCtrl", "ui/ObCap", "ui/ObCapCaller", true);
        expectFails(() -> HostUiDiscovery.discover(HostBytecodeIndex.read(dupUiBuilder.writeJar(root.resolve("ui-dup.jar")))),
                "HostUiDiscovery duplicate root");

        // DesktopHooks.NAVIGATION & PLAYER_MENU with nested classes outside Compose.
        var desktopBuilder = new SyntheticHostBuilder().addNoiseClasses("androidx/compose/ui", 3);
        addDesktopHookClasses(desktopBuilder, "relocated/nested/Outer$ObRelocNav", "relocated/nested/Outer$ObRelocMenu", false);
        Path desktopJar = desktopBuilder.writeJar(root.resolve("desktop-hooks.jar"));
        Path cacheFile = root.resolve("desktop-cache").resolve("hook-points.properties");
        try (var loader = new URLClassLoader(new URL[]{desktopJar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            var coldHooks = new SpwHooks(loader, HookPointCache.at(cacheFile));
            var nav = coldHooks.resolve(DesktopHooks.NAVIGATION);
            var menu = coldHooks.resolve(DesktopHooks.PLAYER_MENU);
            if (!"relocated.nested.Outer$ObRelocNav".equals(nav.caller().getName())
                    || !"relocated.nested.Outer$ObRelocMenu".equals(menu.getDeclaringClass().getName())) {
                throw new AssertionError("unexpected DesktopHooks results: nav=" + nav + ", menu=" + menu);
            }
            // Warm cache hit via fresh SpwHooks + fresh HookPointCache.
            var warmHooks = new SpwHooks(loader, HookPointCache.at(cacheFile));
            if (!nav.equals(warmHooks.resolve(DesktopHooks.NAVIGATION))
                    || !menu.equals(warmHooks.resolve(DesktopHooks.PLAYER_MENU))) {
                throw new AssertionError("DesktopHooks warm cache mismatch");
            }
        }

        // Duplicate DesktopHooks match -> reject.
        var dupDesktopBuilder = new SyntheticHostBuilder();
        addDesktopHookClasses(dupDesktopBuilder, "androidx/compose/ui/ObNav1", "androidx/compose/ui/ObMenu1", true);
        Path dupDesktopJar = dupDesktopBuilder.writeJar(root.resolve("desktop-hooks-dup.jar"));
        try (var loader = new URLClassLoader(new URL[]{dupDesktopJar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            var hooks = new SpwHooks(loader);
            expectFails(() -> hooks.resolve(DesktopHooks.NAVIGATION), "DesktopHooks duplicate navigation");
            expectFails(() -> hooks.resolve(DesktopHooks.PLAYER_MENU), "DesktopHooks duplicate playerMenu");
        }
    }

    private static void checkControlCalls(Path root) throws Exception {
        String descriptor = "(J" + COMPOSER + "I)V";
        String marker = "com.xuncorp.voxzen.ui.player.mini.PlatformPlaybackQueueControl (PlatformPlaybackControls.desktop.kt:1)";
        for (int count : List.of(1, 2)) {
            var builder = new SyntheticHostBuilder();
            int flags = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
            builder.addClass("ui/Control", cw ->
                SyntheticHostBuilder.emitMethod(cw, flags, "queue", descriptor, null, mv -> {
                    // Multiple trace strings still identify one method.
                    for (int i = 0; i < 2; i++) {
                        mv.visitLdcInsn(marker);
                        mv.visitInsn(Opcodes.POP);
                    }
                    mv.visitInsn(Opcodes.RETURN);
                }));
            builder.addClass("ui/Caller", cw ->
                SyntheticHostBuilder.emitMethod(cw, flags, "render", descriptor, null, mv -> {
                    for (int i = 0; i < count; i++) {
                        mv.visitInsn(Opcodes.LCONST_0);
                        mv.visitInsn(Opcodes.ACONST_NULL);
                        mv.visitInsn(Opcodes.ICONST_0);
                        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "ui/Control", "queue", descriptor, false);
                    }
                    mv.visitInsn(Opcodes.RETURN);
                }));
            var index = HostBytecodeIndex.read(builder.writeJar(root.resolve("control-" + count + ".jar")));
            if (count == 1) {
                var site = DesktopDiscovery.discoverQueueControl(index);
                if (!site.caller().equals("ui/Caller")) throw new AssertionError(site);
            } else {
                expectFails(() -> DesktopDiscovery.discoverQueueControl(index), "duplicate control invocation");
            }
        }
    }

    private static void addHostUiClasses(
            SyntheticHostBuilder builder, String navPage, String navCaller, String navCtrl,
            String capOwner, String capCaller, boolean duplicateNavRoot) {
        String compose = "(" + COMPOSER + "I)V";
        String stack = "Landroidx/navigation3/runtime/NavBackStack;";
        String captionDesc = "(" + FN0 + "Ljava/lang/String;" + MODIFIER + "ZLjava/lang/String;F" + FN3 + COMPOSER + "II)V";
        String captionInnerDesc = "(" + FN0 + "Ljava/lang/String;" + MODIFIER + "ZLjava/lang/String;" + FN3 + ")V";

        builder.addClass(navCtrl, cw -> {
            cw.visitField(Opcodes.ACC_PRIVATE, "fStack", stack, null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "fPlayer", "L" + SHEET_STATE + ";", null, null).visitEnd();
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "getStack", "()" + stack, null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, navCtrl, "fStack", stack);
                mv.visitInsn(Opcodes.ARETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "goBack", "()V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, navCtrl, "fStack", stack);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "kotlin/collections/CollectionsKt", "removeLastOrNull", "(Ljava/util/List;)Ljava/lang/Object;", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, navCtrl, "fPlayer", "L" + SHEET_STATE + ";");
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SHEET_STATE, "isExp", "()Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "navTo", "(Ljava/lang/Object;)V", null, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, navCtrl, "fStack", stack);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "kotlin/jvm/internal/Intrinsics", "areEqual", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "androidx/navigation3/runtime/NavBackStack", "add", "(Ljava/lang/Object;)Z", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "doCollapse", "()V", null, mv -> {
                mv.visitFieldInsn(Opcodes.GETSTATIC, navCtrl + "$PlayerSheetRequest", "Collapse", "Ljava/lang/Object;");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "kotlinx/coroutines/channels/Channel", "trySend-JP2dKIU", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(navPage, cw -> {
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "localNav",
                    "Landroidx/compose/runtime/ProvidableCompositionLocal;", null, null).visitEnd();
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "content", compose, null, mv -> {
                mv.visitFieldInsn(Opcodes.GETSTATIC, navPage, "localNav", "Landroidx/compose/runtime/ProvidableCompositionLocal;");
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, navCtrl, "getStack", "()" + stack, false);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "androidx/navigation3/ui/NavDisplayKt", "NavDisplay", compose, false);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "root", compose, null, mv -> {
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "androidx/compose/animation/SharedTransitionScopeKt", "SharedTransitionLayout", "()V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
            if (duplicateNavRoot) {
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "root2", compose, null, mv -> {
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "androidx/compose/animation/SharedTransitionScopeKt", "SharedTransitionLayout", "()V", false);
                    mv.visitInsn(Opcodes.RETURN);
                });
            }
        });

        builder.addClass(navCaller, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "callRoot", compose, null, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, navPage, "root", compose, false);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "closeWin",
                    "(Landroidx/compose/ui/window/ApplicationScope;)Lkotlin/Unit;", null, mv -> {
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/xuncorp/voxzen/util/AppConfig", "getCloseMainWindowStrategy", "()I", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "androidx/compose/ui/window/ApplicationScope", "exitApplication", "()V", true);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            });
        });

        builder.addClass(capOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "captionBtn", captionDesc, null, mv -> {
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, capOwner, "captionImpl", captionInnerDesc, false);
                mv.visitInsn(Opcodes.RETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "captionEntry", compose, null, mv -> {
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, capOwner, "captionBtn", captionDesc, false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        builder.addClass(capCaller, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "mountCaption", compose, null, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, capOwner, "captionEntry", compose, false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });
    }

    private static void addDesktopHookClasses(
            SyntheticHostBuilder builder, String navCaller, String menuOwner, boolean duplicate) {
        String navOwner = SpwHooks.NAVIGATION.replace('.', '/');
        String compose = "(" + COMPOSER + "I)V";
        String scope = "com/moriafly/salt/ui/popup/PopupMenuScope";

        builder.addInterface("androidx/compose/runtime/Composer", cw -> {});
        builder.addInterface(scope, cw -> {});
        builder.addClass(navOwner, cw -> {
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "AppNavigation", compose, null, mv -> mv.visitInsn(Opcodes.RETURN));
        });

        for (int i = 0; i < (duplicate ? 2 : 1); i++) {
            String curNav = i == 0 ? navCaller : navCaller + "Dup";
            builder.addClass(curNav, cw -> {
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "hostCall", compose, null, mv -> {
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ICONST_0);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, navOwner, "AppNavigation", compose, false);
                    mv.visitInsn(Opcodes.RETURN);
                });
            });
            String curMenu = i == 0 ? menuOwner : menuOwner + "Dup";
            builder.addClass(curMenu, cw -> {
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "buildMenu",
                        "(Ljava/lang/String;L" + scope + ";)Lkotlin/Unit;", null, mv -> {
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/xuncorp/voxzen/util/AppConfig", "getDesktopLyrics", "()Z", false);
                    mv.visitInsn(Opcodes.POP);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, scope, "item$default", "()V", false);
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ARETURN);
                });
            });
        }
    }

    // --- 6. AudioHooks ---

    private static void checkAudioHooks(Path root) throws Exception {
        var builder = new SyntheticHostBuilder().addNoiseClasses("com/xuncorp/pisces/bass/impl", 3);
        addAudioHookClasses(builder, "relocated/audio/ObDecoder", false);
        Path jar = builder.writeJar(root.resolve("audio-hooks.jar"));
        Path cacheFile = root.resolve("audio-cache").resolve("hook-points.properties");

        try (var loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            var coldHooks = new SpwHooks(loader, HookPointCache.at(cacheFile));
            var stream = coldHooks.resolve(AudioHooks.FILE_STREAM);
            var decoder = coldHooks.resolve(AudioHooks.FILE_DECODER);
            if (!"createStream".equals(stream.getName())
                    || !"relocated.audio.ObDecoder".equals(decoder)) {
                throw new AssertionError("unexpected AudioHooks: stream=" + stream + ", decoder=" + decoder);
            }
            var warmHooks = new SpwHooks(loader, HookPointCache.at(cacheFile));
            if (!decoder.equals(warmHooks.resolve(AudioHooks.FILE_DECODER))) {
                throw new AssertionError("AudioHooks warm cache mismatch");
            }
        }

        // Duplicate decoder -> reject.
        var dupBuilder = new SyntheticHostBuilder();
        addAudioHookClasses(dupBuilder, "relocated/audio/ObDecoder", true);
        Path dupJar = dupBuilder.writeJar(root.resolve("audio-hooks-dup.jar"));
        try (var loader = new URLClassLoader(new URL[]{dupJar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            expectFails(() -> new SpwHooks(loader).resolve(AudioHooks.FILE_DECODER), "AudioHooks duplicate decoder");
        }
    }

    private static void addAudioHookClasses(SyntheticHostBuilder builder, String decoderInternal, boolean duplicate) {
        String bass = "com/moriafly/bass/BASS";
        builder.addClass(bass, cw -> {
            // Unrelated overload to ensure exact parameter matching.
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "createStream", "(Ljava/lang/String;)I", null, mv -> {
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
            });
            SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "createStream", "(Ljava/lang/String;JJI)I", null, mv -> {
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitInsn(Opcodes.IRETURN);
            });
        });
        for (int i = 0; i < (duplicate ? 2 : 1); i++) {
            String cur = i == 0 ? decoderInternal : decoderInternal + "Dup";
            builder.addClass(cur, cw -> {
                SyntheticHostBuilder.emitMethod(cw, Opcodes.ACC_PUBLIC, "open", "()I", null, mv -> {
                    mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.LCONST_0);
                    mv.visitInsn(Opcodes.LCONST_0);
                    mv.visitInsn(Opcodes.ICONST_0);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, bass, "createStream", "(Ljava/lang/String;JJI)I", false);
                    mv.visitInsn(Opcodes.IRETURN);
                });
            });
        }
    }

    // --- 7. Combined Real Targets in Single-Pass HostArchiveScan ---

    private static void checkCombinedRealTargetsScan(Path root) throws Exception {
        var builder = new SyntheticHostBuilder().addNoiseClasses("combo/noise", 20);
        addLyricsClasses(builder, "combo/LyrPl", "combo/LyrCt", "m", 1, Opcodes.ICONST_0,
                List.of("LContainer;", "onLineTime", "onTime", "onClick"));
        addMixClasses(builder, "combo/Ctrl", "combo/Eng", "combo/Prep", "combo/Act", "combo/Handoff", "combo/Stream", 2, false);
        addNativePlayerClasses(builder, "combo/Page", "combo/Surf", "combo/Theme", "combo/Cover", "combo/Mini",
                "combo/Mode", "combo/Bottom", Opcodes.ICONST_0, false);

        int expectedClasses = builder.classCount();
        Path comboJar = builder.writeJar(root.resolve("combo-host.jar"));
        Path cacheFile = root.resolve("combo-cache").resolve("hook-points.properties");

        try (var loader = new URLClassLoader(new URL[]{comboJar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            // Cold pass: all 3 real targets resolved in ONE single JAR pass.
            var coldScan = HostArchiveScan.create(comboJar.toFile(), HookPointCache.at(cacheFile));
            var kLyrics = coldScan.add(NativeLyricsTarget.scanTarget());
            var kMix = coldScan.add(MixTargets.scanTarget(loader));
            var kPlayer = coldScan.add(NativePlayerTarget.scanTarget());
            var cold = coldScan.execute();

            if (!cold.scannedArchive() || cold.scannedEntries() != expectedClasses) {
                throw new AssertionError("expected single pass of " + expectedClasses + " classes, got " + cold.scannedEntries());
            }
            if (!cold.isSuccess(kLyrics) || !cold.isSuccess(kMix) || !cold.isSuccess(kPlayer)) {
                throw new AssertionError("combined scan failed: lyrics=" + cold.failure(kLyrics)
                        + ", mix=" + cold.failure(kMix) + ", player=" + cold.failure(kPlayer));
            }

            // Warm pass: 0 scanned entries, all 3 cached.
            var warmCache = HookPointCache.at(cacheFile);
            var warmScan = HostArchiveScan.create(comboJar.toFile(), warmCache);
            var wLyrics = warmScan.add(NativeLyricsTarget.scanTarget());
            var wMix = warmScan.add(MixTargets.scanTarget(loader));
            var wPlayer = warmScan.add(NativePlayerTarget.scanTarget());
            var warm = warmScan.execute();

            if (warm.scannedArchive() || warm.scannedEntries() != 0
                    || !warm.wasCached(wLyrics) || !warm.wasCached(wMix) || !warm.wasCached(wPlayer)) {
                throw new AssertionError("combined warm pass did not reuse all 3 cached targets");
            }

            // Single-point invalidation: invalidate only lyrics, mix & player stay cached.
            warmCache.invalidate(NativeLyricsTarget.POINT_ID);
            var partialScan = HostArchiveScan.create(comboJar.toFile(), warmCache);
            var pLyrics = partialScan.add(NativeLyricsTarget.scanTarget());
            var pMix = partialScan.add(MixTargets.scanTarget(loader));
            var pPlayer = partialScan.add(NativePlayerTarget.scanTarget());
            var partial = partialScan.execute();

            if (!partial.scannedArchive() || partial.wasCached(pLyrics)
                    || !partial.wasCached(pMix) || !partial.wasCached(pPlayer)) {
                throw new AssertionError("combined single-point invalidation mismatch");
            }
        }

        // Failure isolation with real targets: break ONLY lyrics (duplicate call site) while mix & player stay valid.
        var brokenLyricsBuilder = new SyntheticHostBuilder().addNoiseClasses("combo2/noise", 10);
        addLyricsClasses(brokenLyricsBuilder, "combo2/LyrPl", "combo2/LyrCt", "m", 2, Opcodes.ICONST_0,
                List.of("LContainer;", "onLineTime", "onTime", "onClick"));
        addMixClasses(brokenLyricsBuilder, "combo2/Ctrl", "combo2/Eng", "combo2/Prep", "combo2/Act", "combo2/Handoff", "combo2/Stream", 2, false);
        addNativePlayerClasses(brokenLyricsBuilder, "combo2/Page", "combo2/Surf", "combo2/Theme", "combo2/Cover", "combo2/Mini",
                "combo2/Mode", "combo2/Bottom", Opcodes.ICONST_0, false);

        Path brokenJar = brokenLyricsBuilder.writeJar(root.resolve("combo-broken-lyrics.jar"));
        Path brokenCacheFile = root.resolve("combo-broken-cache").resolve("hook-points.properties");
        try (var loader = new URLClassLoader(new URL[]{brokenJar.toUri().toURL()}, HostVariationFixture.class.getClassLoader())) {
            var scan = HostArchiveScan.create(brokenJar.toFile(), HookPointCache.at(brokenCacheFile));
            var kLyrics = scan.add(NativeLyricsTarget.scanTarget());
            var kMix = scan.add(MixTargets.scanTarget(loader));
            var kPlayer = scan.add(NativePlayerTarget.scanTarget());
            var res = scan.execute();

            if (res.isSuccess(kLyrics) || res.failure(kLyrics) == null) {
                throw new AssertionError("expected broken lyrics target to fail");
            }
            if (!res.isSuccess(kMix) || !res.isSuccess(kPlayer)) {
                throw new AssertionError("sibling real targets failed when lyrics broke: mix="
                        + res.failure(kMix) + ", player=" + res.failure(kPlayer));
            }
            // Verify mix & player were persisted to cache despite lyrics failing.
            var verifyScan = HostArchiveScan.create(brokenJar.toFile(), HookPointCache.at(brokenCacheFile));
            var vMix = verifyScan.add(MixTargets.scanTarget(loader));
            var vPlayer = verifyScan.add(NativePlayerTarget.scanTarget());
            var vRes = verifyScan.execute();
            if (vRes.scannedArchive() || !vRes.wasCached(vMix) || !vRes.wasCached(vPlayer)) {
                throw new AssertionError("healthy sibling targets were not cached after lyrics failure");
            }
        }
    }

    @FunctionalInterface
    private interface Action {
        void run() throws Throwable;
    }

    private static void expectFails(Action action, String label) {
        try {
            action.run();
        } catch (Throwable expected) {
            return;
        }
        throw new AssertionError(label + ": expected failure but succeeded");
    }

    private static void deleteTree(Path root) {
        try (var walk = Files.walk(root)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }
}
