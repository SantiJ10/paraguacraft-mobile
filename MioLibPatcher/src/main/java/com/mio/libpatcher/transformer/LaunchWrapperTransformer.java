package com.mio.libpatcher.transformer;

import javassist.CtClass;
import javassist.CtConstructor;

/**
 * Forge 1.12.2 / 1.8.9 LaunchWrapper casts AppClassLoader to URLClassLoader.
 * That throws ClassCastException on Java 9+. Rewrite the constructor to read java.class.path.
 */
public class LaunchWrapperTransformer implements BaseTransformer {
    @Override
    public String getTargetClassName() {
        return "net.minecraft.launchwrapper.Launch";
    }

    @Override
    public void transform(CtClass clazz) throws Throwable {
        CtConstructor ctor = clazz.getDeclaredConstructor(new CtClass[0]);
        ctor.setBody("{"
                + "java.net.URL[] urls;"
                + "java.lang.ClassLoader cl = getClass().getClassLoader();"
                + "if (cl instanceof java.net.URLClassLoader) {"
                + "  urls = ((java.net.URLClassLoader) cl).getURLs();"
                + "} else {"
                + "  java.util.ArrayList list = new java.util.ArrayList();"
                + "  String cp = java.lang.System.getProperty(\"java.class.path\", \"\");"
                + "  String[] parts = cp.split(java.io.File.pathSeparator);"
                + "  for (int i = 0; i < parts.length; i++) {"
                + "    if (parts[i] == null || parts[i].length() == 0) continue;"
                + "    try { list.add(new java.io.File(parts[i]).toURI().toURL()); }"
                + "    catch (java.lang.Exception ignored) {}"
                + "  }"
                + "  urls = (java.net.URL[]) list.toArray(new java.net.URL[0]);"
                + "}"
                + "classLoader = new net.minecraft.launchwrapper.LaunchClassLoader(urls);"
                + "blackboard = new java.util.HashMap();"
                + "java.lang.Thread.currentThread().setContextClassLoader(classLoader);"
                + "}");
    }
}
