package com.mio.libpatcher.transformer;

import javassist.CannotCompileException;
import javassist.CtClass;
import javassist.CtConstructor;
import javassist.CtMethod;
import javassist.expr.ExprEditor;
import javassist.expr.MethodCall;

import java.util.Arrays;
import java.util.List;

/**
 * Forge 1.8.9 / 1.12.2 install FMLSecurityManager in FMLTweaker.
 * On Android Java 8 that causes ClassCircularityError: java/lang/ClassLoader$1
 * when URLClassLoader.getPermissions runs (FMLTweaker.acceptOptions).
 */
public class FMLSecurityManagerTransformer implements BaseTransformer {
    @Override
    public List<String> getTargetClassNames() {
        return Arrays.asList(
                "net.minecraftforge.fml.relauncher.FMLSecurityManager",
                "cpw.mods.fml.relauncher.FMLSecurityManager",
                "net.minecraftforge.fml.common.launcher.FMLTweaker",
                "cpw.mods.fml.common.launcher.FMLTweaker"
        );
    }

    @Override
    public void transform(CtClass clazz) throws Throwable {
        if (clazz.getName().endsWith("FMLSecurityManager")) {
            for (CtMethod m : clazz.getDeclaredMethods()) {
                if ("checkPermission".equals(m.getName())) {
                    m.setBody("{ return; }");
                }
            }
            return;
        }
        for (CtConstructor ctor : clazz.getDeclaredConstructors()) {
            ctor.instrument(new ExprEditor() {
                @Override
                public void edit(MethodCall m) throws CannotCompileException {
                    if ("java.lang.System".equals(m.getClassName())
                            && "setSecurityManager".equals(m.getMethodName())) {
                        m.replace("{}");
                    }
                }
            });
        }
    }
}
