package com.mio.libpatcher;

import com.mio.libpatcher.transformer.*;
import com.mio.libpatcher.transformer.oshi.CentralProcessor;
import com.mio.libpatcher.transformer.oshi.ProcessorIdentifierTransformer;
import com.mio.libpatcher.util.LogUtil;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MainAgent {

    public static void premain(String agentArgs, Instrumentation inst) {
        LogUtil.info("MioPatcher is running!");
        addTransformer(inst, false);
    }

    public static void agentmain(String agentArgs, Instrumentation inst) {
        addTransformer(inst, true);
    }

    private static void addTransformer(Instrumentation inst, boolean isAgentmain) {
        List<BaseTransformer> transformers = createTransformers();
        // Pre-index all target classes by JVM internal slash name (e.g. "com/mojang/...")
        // for O(1) zero-allocation dispatch across 20,000+ loaded classes at startup.
        Map<String, List<BaseTransformer>> byInternalName = new HashMap<>();
        Set<String> dottedTargets = new HashSet<>();
        for (BaseTransformer t : transformers) {
            List<String> names = t.getTargetClassNames();
            if (names != null) {
                for (String dotted : names) {
                    if (dotted == null || dotted.isEmpty()) continue;
                    dottedTargets.add(dotted);
                    String internal = dotted.replace('.', '/');
                    byInternalName.computeIfAbsent(internal, k -> new ArrayList<>(1)).add(t);
                }
            }
        }

        ClassFileTransformer dispatcher = new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                                    ProtectionDomain protectionDomain, byte[] classfileBuffer) throws IllegalClassFormatException {
                if (className == null) return null;
                List<BaseTransformer> matched = byInternalName.get(className);
                if (matched == null) return null;
                byte[] current = classfileBuffer;
                for (BaseTransformer t : matched) {
                    byte[] next = t.transform(loader, className, classBeingRedefined, protectionDomain, current);
                    if (next != null) current = next;
                }
                return current;
            }
        };

        inst.addTransformer(dispatcher, true);
        if (isAgentmain) {
            retransformLoadedClasses(inst, dottedTargets);
        }
    }

    private static void retransformLoadedClasses(Instrumentation inst, Set<String> targetClasses) {
        for (Class<?> aClass : inst.getAllLoadedClasses()) {
            if (!targetClasses.contains(aClass.getName())) {
                continue;
            }
            LogUtil.info("Transform class:" + aClass.getName());
            try {
                inst.retransformClasses(aClass);
            } catch (UnmodifiableClassException e) {
                LogUtil.error("Failed to retransform class: " + aClass.getName(), e);
            }
        }
    }

    private static List<BaseTransformer> createTransformers() {
        List<BaseTransformer> transformers = new ArrayList<>();
        transformers.add(new TTSTransformer());
        transformers.add(new LibraryTransformer());
        transformers.add(new SystemInfoTransformer());
        transformers.add(new RandomPatchesTransformer());
        transformers.add(new ProcessorIdentifierTransformer());
        transformers.add(new CentralProcessor());
        transformers.add(new SodiumLikeModTransformer());
        transformers.add(new SQLTransformer());
        transformers.add(new FabricLoaderTransformer());
        transformers.add(new ForgeModDirTransformer());
        transformers.add(new CreateTransformer());
        transformers.add(new SableRapierLibTransformer());
        transformers.add(new VeilImGuiTransformer());
        transformers.add(new AxiomTransformer());
        transformers.add(new ALC10Transformer());
        transformers.add(new ASMTransformer());
        transformers.add(new SmoothFontTransformer());
        transformers.add(new LaunchWrapperTransformer());
        transformers.add(new FMLSecurityManagerTransformer());
        transformers.add(new RenderPearlTransformer());
        return transformers;
    }

}
