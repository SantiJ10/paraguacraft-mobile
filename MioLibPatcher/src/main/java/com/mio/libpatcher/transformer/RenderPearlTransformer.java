package com.mio.libpatcher.transformer;

import com.mio.libpatcher.util.LogUtil;
import javassist.CannotCompileException;
import javassist.CtClass;
import javassist.CtConstructor;
import javassist.CtField;
import javassist.CtMethod;
import javassist.bytecode.CodeAttribute;
import javassist.bytecode.CodeIterator;
import javassist.bytecode.Opcode;
import javassist.expr.ExprEditor;
import javassist.expr.MethodCall;

import java.util.ArrayList;
import java.util.List;

/**
 * Patches Minecraft 26.x RenderPearl (com.mojang.renderpearl) backend initialization on Android:
 * 1. GlBackend.loadLibrary(): bypasses "glGetError mismatch" pointer identity check between LWJGL FunctionProvider and SDL_GL_GetProcAddress.
 * 2. VulkanBackend.loadLibrary(): bypasses "vkGetInstanceProcAddr mismatch" pointer identity check between LWJGL FunctionProvider and SDL_Vulkan_GetVkGetInstanceProcAddr.
 * 3. GlBackend.createWindow(): reuses a single landscape SDL3 window across RenderPearl's hidden utility window, test window, and main game window because Android SDL3 only supports one SDL_Window.
 * 4. GlDevice.<init>: relaxes SDL_GL_GetAttribute(MAJOR/MINOR) >= 3.3 check and prevents destroying the shared SDL_Window during test window cleanup.
 * 5. MessageBox: logs errors to stderr instead of calling SDL_ShowSimpleMessageBox on Android.
 */
public class RenderPearlTransformer implements BaseTransformer {

    @Override
    public List<String> getTargetClassNames() {
        List<String> list = new ArrayList<>();
        list.add("com.mojang.renderpearl.backend.opengl.GlBackend");
        list.add("com.mojang.renderpearl.backend.vulkan.VulkanBackend");
        list.add("com.mojang.renderpearl.backend.opengl.GlDevice");
        list.add("com.mojang.blaze3d.platform.MessageBox");
        return list;
    }

    @Override
    public void transform(CtClass clazz) throws Throwable {
        String name = clazz.getName();
        if ("com.mojang.renderpearl.backend.opengl.GlBackend".equals(name)) {
            CtMethod loadLibrary = clazz.getDeclaredMethod("loadLibrary");
            patchLoadLibraryPointerCheck(loadLibrary, name);
            patchGlBackendCreateWindow(clazz);
        } else if ("com.mojang.renderpearl.backend.vulkan.VulkanBackend".equals(name)) {
            CtMethod loadLibrary = clazz.getDeclaredMethod("loadLibrary");
            patchLoadLibraryPointerCheck(loadLibrary, name);
        } else if ("com.mojang.renderpearl.backend.opengl.GlDevice".equals(name)) {
            for (CtConstructor ctor : clazz.getDeclaredConstructors()) {
                patchGlDeviceVersionCheck(ctor);
                patchGlDeviceDestroyWindow(ctor);
            }
        } else if ("com.mojang.blaze3d.platform.MessageBox".equals(name)) {
            patchMessageBox(clazz);
        }
    }

    private void patchGlBackendCreateWindow(CtClass clazz) throws Exception {
        try {
            CtField sharedWinField = CtField.make("public static long sSharedSdlWindow = 0L;", clazz);
            clazz.addField(sharedWinField);
        } catch (Exception ignored) {
        }
        for (CtMethod method : clazz.getDeclaredMethods()) {
            if ("createWindow".equals(method.getName()) && method.getParameterTypes().length == 4) {
                method.setBody(
                        "{\n" +
                        "    if (sSharedSdlWindow != 0L) {\n" +
                        "        if ($1 != null && !$1.contains(\"Hidden\")) {\n" +
                        "            org.lwjgl.sdl.SDLVideo.SDL_SetWindowTitle(sSharedSdlWindow, $1);\n" +
                        "            if ($2 >= 320 && $3 >= 240 && $2 > $3) {\n" +
                        "                org.lwjgl.sdl.SDLVideo.SDL_SetWindowSize(sSharedSdlWindow, $2, $3);\n" +
                        "            }\n" +
                        "            org.lwjgl.sdl.SDLVideo.SDL_ShowWindow(sSharedSdlWindow);\n" +
                        "        }\n" +
                        "        return sSharedSdlWindow;\n" +
                        "    }\n" +
                        "    int defW = Math.max(854, Integer.getInteger(\"glfwstub.windowWidth\", 1280).intValue());\n" +
                        "    int defH = Math.max(480, Integer.getInteger(\"glfwstub.windowHeight\", 720).intValue());\n" +
                        "    if (defW < defH) { int tmp = defW; defW = defH; defH = tmp; }\n" +
                        "    int safeW = ($2 >= 320 && $3 >= 240 && $2 > $3) ? $2 : defW;\n" +
                        "    int safeH = ($2 >= 320 && $3 >= 240 && $2 > $3) ? $3 : defH;\n" +
                        "    long flags = (2L | $4) & ~8L;\n" +
                        "    long win = org.lwjgl.sdl.SDLVideo.SDL_CreateWindow($1, safeW, safeH, flags);\n" +
                        "    if (win == 0L) {\n" +
                        "        throw new com.mojang.renderpearl.api.device.BackendCreationException(\"Failed to create window: \" + org.lwjgl.sdl.SDLError.SDL_GetError());\n" +
                        "    }\n" +
                        "    sSharedSdlWindow = win;\n" +
                        "    return win;\n" +
                        "}"
                );
                LogUtil.info("Patched GlBackend.createWindow() to share single landscape SDL3 window on Android");
            }
        }
    }

    private void patchGlDeviceDestroyWindow(CtConstructor ctor) throws Exception {
        ctor.instrument(new ExprEditor() {
            @Override
            public void edit(MethodCall m) throws CannotCompileException {
                if ("org.lwjgl.sdl.SDLVideo".equals(m.getClassName())
                        && "SDL_DestroyWindow".equals(m.getMethodName())) {
                    m.replace("{ }");
                    LogUtil.info("Suppressed SDL_DestroyWindow on shared window in GlDevice.<init>");
                }
            }
        });
    }

    private void patchMessageBox(CtClass clazz) {
        for (CtMethod m : clazz.getDeclaredMethods()) {
            try {
                if ("error".equals(m.getName())) {
                    m.setBody("{ System.err.println(\"[RenderPearl MessageBox ERROR] [\" + $1 + \"]: \" + $2); }");
                    LogUtil.info("Patched MessageBox.error()");
                } else if ("errorWithContinue".equals(m.getName())) {
                    m.setBody("{ System.err.println(\"[RenderPearl MessageBox CONTINUE] [\" + $1 + \"]: \" + $2); return true; }");
                    LogUtil.info("Patched MessageBox.errorWithContinue()");
                }
            } catch (Exception e) {
                LogUtil.error("Failed to patch MessageBox." + m.getName(), e);
            }
        }
    }

    private void patchLoadLibraryPointerCheck(CtMethod method, String className) throws Exception {
        CodeAttribute ca = method.getMethodInfo().getCodeAttribute();
        if (ca == null) return;
        CodeIterator it = ca.iterator();
        int lastInvokeInterface = -1;
        while (it.hasNext()) {
            int pos = it.next();
            int op = it.byteAt(pos);
            if (op == Opcode.INVOKEINTERFACE) {
                lastInvokeInterface = pos;
            } else if (op == Opcode.LCMP && lastInvokeInterface >= 0) {
                int startReplace = lastInvokeInterface + 5;
                if (pos > startReplace) {
                    it.writeByte(Opcode.DUP2, startReplace);
                    for (int i = startReplace + 1; i < pos; i++) {
                        it.writeByte(Opcode.NOP, i);
                    }
                    LogUtil.info("Patched RenderPearl pointer check in " + className + ".loadLibrary()");
                    return;
                }
            }
        }
    }

    private void patchGlDeviceVersionCheck(CtConstructor ctor) throws Exception {
        CodeAttribute ca = ctor.getMethodInfo().getCodeAttribute();
        if (ca == null) return;
        CodeIterator it = ca.iterator();
        int prevPos = -1;
        while (it.hasNext()) {
            int pos = it.next();
            int op = it.byteAt(pos);
            if ((op == Opcode.IF_ICMPLT || op == Opcode.IF_ICMPGE) && prevPos >= 0) {
                if (it.byteAt(prevPos) == Opcode.ICONST_3) {
                    it.writeByte(Opcode.ICONST_0, prevPos);
                    LogUtil.info("Relaxed RenderPearl GL version check at offset " + prevPos);
                }
            }
            prevPos = pos;
        }
    }
}
