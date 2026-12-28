package io.github.gaboron.spwhooks;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/**
 * Reusable ASM-based synthetic host class and JAR builder for offline point-resolution tests.
 */
final class SyntheticHostBuilder {
    private final Map<String, byte[]> classes = new LinkedHashMap<>();

    SyntheticHostBuilder addClass(String internalName, Consumer<ClassWriter> emitter) {
        var cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitter.accept(cw);
        cw.visitEnd();
        classes.put(internalName + ".class", cw.toByteArray());
        return this;
    }

    SyntheticHostBuilder addClass(String internalName, String superName, String[] interfaces, Consumer<ClassWriter> emitter) {
        var cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, internalName, null, superName, interfaces);
        emitter.accept(cw);
        cw.visitEnd();
        classes.put(internalName + ".class", cw.toByteArray());
        return this;
    }

    SyntheticHostBuilder addInterface(String internalName, Consumer<ClassWriter> emitter) {
        var cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                internalName, null, "java/lang/Object", null);
        emitter.accept(cw);
        cw.visitEnd();
        classes.put(internalName + ".class", cw.toByteArray());
        return this;
    }

    SyntheticHostBuilder addNoiseClasses(String packagePrefix, int count) {
        for (int i = 0; i < count; i++) {
            final int idx = i;
            String name = packagePrefix + "/Noise" + idx;
            addClass(name, cw -> {
                emitDefaultConstructor(cw);
                var mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "noop" + idx, "()V", null, null);
                mv.visitCode();
                mv.visitLdcInsn("noise.marker." + idx);
                mv.visitInsn(Opcodes.POP);
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(1, 0);
                mv.visitEnd();
            });
        }
        return this;
    }

    int classCount() {
        return classes.size();
    }

    Path writeJar(Path target) throws IOException {
        try (var out = new JarOutputStream(Files.newOutputStream(target))) {
            for (var entry : classes.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return target;
    }

    static void emitDefaultConstructor(ClassWriter cw) {
        var mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
    }

    static void emitKotlinMetadataD2(ClassWriter cw, List<String> d2) {
        AnnotationVisitor av = cw.visitAnnotation("Lkotlin/Metadata;", true);
        AnnotationVisitor arr = av.visitArray("d2");
        for (String value : d2) {
            arr.visit(null, value);
        }
        arr.visitEnd();
        av.visitEnd();
    }

    static void emitMethod(ClassWriter cw, int access, String name, String desc, String signature,
                           Consumer<MethodVisitor> body) {
        var mv = cw.visitMethod(access, name, desc, signature, null);
        if (body != null) {
            mv.visitCode();
            body.accept(mv);
            mv.visitMaxs(0, 0);
        }
        mv.visitEnd();
    }

    static void emitFieldAndGetter(ClassWriter cw, String owner, String fieldName, String fieldDesc, String getterName) {
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, fieldName, fieldDesc, null, null).visitEnd();
        emitMethod(cw, Opcodes.ACC_PUBLIC, getterName, "()" + fieldDesc, null, mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, owner, fieldName, fieldDesc);
            mv.visitInsn(returnOpcode(fieldDesc));
        });
    }

    static void pushDefault(MethodVisitor mv, String desc) {
        switch (desc) {
            case "Z", "B", "C", "S", "I" -> mv.visitInsn(Opcodes.ICONST_0);
            case "J" -> mv.visitInsn(Opcodes.LCONST_0);
            case "F" -> mv.visitInsn(Opcodes.FCONST_0);
            case "D" -> mv.visitInsn(Opcodes.DCONST_0);
            default -> mv.visitInsn(Opcodes.ACONST_NULL);
        }
    }

    static int returnOpcode(String desc) {
        return switch (desc) {
            case "V" -> Opcodes.RETURN;
            case "Z", "B", "C", "S", "I" -> Opcodes.IRETURN;
            case "J" -> Opcodes.LRETURN;
            case "F" -> Opcodes.FRETURN;
            case "D" -> Opcodes.DRETURN;
            default -> Opcodes.ARETURN;
        };
    }
}
