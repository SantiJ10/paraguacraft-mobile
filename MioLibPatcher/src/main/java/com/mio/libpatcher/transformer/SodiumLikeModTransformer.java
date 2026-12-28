package com.mio.libpatcher.transformer;

import javassist.CtClass;
import javassist.CtMethod;

import java.util.ArrayList;
import java.util.List;

public class SodiumLikeModTransformer implements BaseTransformer {
    @Override
    public List<String> getTargetClassNames() {
        List<String> nameList = new ArrayList<>();
        nameList.add("net.caffeinemc.mods.sodium.client.compatibility.checks.PostLaunchChecks");
        nameList.add("net.caffeinemc.mods.sodium.client.compatibility.checks.PreLaunchChecks");
        nameList.add("me.jellysquid.mods.sodium.client.compatibility.checks.PostLaunchChecks");
        nameList.add("me.jellysquid.mods.sodium.client.compatibility.checks.PreLaunchChecks");
        nameList.add("org.embeddedt.embeddium.impl.compatibility.checks.LateDriverScanner");
        nameList.add("me.jellysquid.mods.sodium.client.compatibility.checks.LateDriverScanner");
        return nameList;
    }

    @Override
    public void transform(CtClass clazz) throws Throwable {
        for (CtMethod method : clazz.getDeclaredMethods()) {
            String mName = method.getName();
            if ("isUsingPojavLauncher".equals(mName)) {
                setReturnBoolean(clazz, method, false);
            } else if ("isUsingKnownCompatibleLwjglVersion".equals(mName)) {
                setReturnBoolean(clazz, method, true);
            } else if ("checkEnvironment".equals(mName) || "checkLwjglRuntimeVersion".equals(mName)) {
                setReturnVoid(clazz, method);
            }
        }
    }

    private static void setReturnBoolean(CtClass clazz, CtMethod method, boolean value) {
        try {
            method.setBody(value ? "{return true;}" : "{return false;}");
        } catch (Throwable t) {
            javassist.bytecode.Bytecode bc = new javassist.bytecode.Bytecode(clazz.getClassFile().getConstPool(), 1, 1);
            bc.addIconst(value ? 1 : 0);
            bc.addOpcode(javassist.bytecode.Opcode.IRETURN);
            method.getMethodInfo().setCodeAttribute(bc.toCodeAttribute());
        }
    }

    private static void setReturnVoid(CtClass clazz, CtMethod method) {
        try {
            method.setBody("{}");
        } catch (Throwable t) {
            javassist.bytecode.Bytecode bc = new javassist.bytecode.Bytecode(clazz.getClassFile().getConstPool(), 0, 1);
            bc.addOpcode(javassist.bytecode.Opcode.RETURN);
            method.getMethodInfo().setCodeAttribute(bc.toCodeAttribute());
        }
    }
}
