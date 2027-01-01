package io.github.gaboron.spwhooks;

import java.io.*;
import java.lang.classfile.*;
import java.lang.classfile.instruction.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.regex.Pattern;

/** Read labelled data-class projections without invoking host code or relying on field order. */
public final class ModelFields {
    private ModelFields() {}

    private static final Pattern LABEL = Pattern.compile("(?:^\\w+\\(|, )(\\w+)='?");
    private static final ClassValue<Map<String, Field>> FIELDS = new ClassValue<>() {
        @Override protected Map<String, Field> computeValue(Class<?> type) {
            try {
                var body = SpwHooks.unique(HostSymbols.methods(type).toArray(MethodModel[]::new),
                        m -> m.methodName().equalsString("toString") && m.methodType().equalsString("()Ljava/lang/String;"),
                        type.getName());
                var ops = HostSymbols.code(body);
                var reads = new ArrayList<Field>();
                var labels = new ArrayList<String>();
                for (int i = 0; i < ops.size(); i++) {
                    var op = ops.get(i);
                    if (op instanceof FieldInstruction field && field.opcode() == Opcode.GETFIELD) {
                        if (i == 0 || !(ops.get(i - 1) instanceof LoadInstruction load) || load.slot() != 0
                                || !field.owner().asInternalName().equals(type.getName().replace('.', '/')))
                            throw new IOException("Indirect field projection");
                        reads.add(Members.field(type.getClassLoader(), type.getName(),
                                field.name().stringValue(), field.type().stringValue()));
                    }
                    if (op instanceof InvokeDynamicInstruction concat) {
                        if (!concat.bootstrapMethod().owner().equals(java.lang.constant.ClassDesc.of("java.lang.invoke.StringConcatFactory"))
                                || concat.bootstrapArgs().size() != 1 || !(concat.bootstrapArgs().getFirst() instanceof String recipe)
                                || !labels.isEmpty() || i != 2 * reads.size() || i != ops.size() - 2)
                            throw new IOException("Unsupported concatenation");
                        for (var prefix : recipe.split("\u0001", -1)) {
                            var match = LABEL.matcher(prefix);
                            if (match.find() && match.end() == prefix.length()) labels.add(match.group(1));
                        }
                        if (recipe.chars().filter(c -> c == 1).count() != labels.size())
                            throw new IOException("Unlabelled field");
                    } else if (op instanceof ConstantInstruction c && c.constantValue() instanceof String text) {
                        var match = LABEL.matcher(text);
                        if (match.matches()) {
                            if (labels.size() != reads.size() || i + 4 >= ops.size()
                                    || !(ops.get(i + 1) instanceof InvokeInstruction label)
                                    || !label.owner().asInternalName().equals("java/lang/StringBuilder")
                                    || !(ops.get(i + 3) instanceof FieldInstruction field) || field.opcode() != Opcode.GETFIELD
                                    || !(ops.get(i + 4) instanceof InvokeInstruction append)
                                    || !append.owner().asInternalName().equals("java/lang/StringBuilder")
                                    || !append.name().equalsString("append")) throw new IOException(text);
                            labels.add(match.group(1));
                        }
                    }
                }
                if (labels.isEmpty() || labels.size() != reads.size() || new HashSet<>(reads).size() != reads.size())
                    throw new IOException("Incomplete data projection");
                var fields = new HashMap<String, Field>();
                for (int i = 0; i < labels.size(); i++)
                    if (fields.put(labels.get(i), reads.get(i)) != null) throw new IOException("Duplicate label");
                return Map.copyOf(fields);
            } catch (IOException | ReflectiveOperationException e) {
                throw new IllegalArgumentException(type.getName(), e);
            }
        }
    };

    /** Follow local slots, including wide primitives. Ignore delegating constructors. */
    public static List<Field> constructorFields(Class<?> type, String descriptor) throws Exception {
        var layouts = new HashSet<List<Field>>();
        var owner = type.getName().replace('.', '/');
        for (var body : HostSymbols.methods(type)) {
            if (!body.methodName().equalsString("<init>")) continue;
            var signature = body.methodTypeSymbol();
            var slots = new HashMap<Integer, String>();
            int slot = 1;
            for (var param : signature.parameterList()) {
                var desc = param.descriptorString();
                slots.put(slot, desc);
                slot += desc.equals("D") || desc.equals("J") ? 2 : 1;
            }
            var assignments = new TreeMap<Integer, Field>();
            var ops = HostSymbols.code(body);
            var writes = new HashSet<String>();
            for (int i = 0; i < ops.size(); i++) {
                // Optimizers reuse parameter slots for derived properties after the initial assignments.
                if (ops.get(i) instanceof StoreInstruction store) slots.remove(store.slot());
                if (i < 2) continue;
                if (!(ops.get(i) instanceof FieldInstruction f) || f.opcode() != Opcode.PUTFIELD
                        || !f.owner().asInternalName().equals(owner)
                        || descriptor != null && !f.type().equalsString(descriptor)) continue;
                if (!writes.add(f.name().stringValue())) throw new IOException("Repeated constructor write");
                if (!(ops.get(i - 2) instanceof LoadInstruction self) || self.slot() != 0
                        || !(ops.get(i - 1) instanceof LoadInstruction arg)) continue;
                if (!slots.containsKey(arg.slot())) continue;
                if (!f.type().stringValue().equals(slots.get(arg.slot()))) throw new IOException("Invalid field slot");
                var field = Members.field(type.getClassLoader(), owner, f.name().stringValue(), f.type().stringValue());
                if (assignments.containsValue(field) || assignments.put(arg.slot(), field) != null)
                    throw new IOException("Ambiguous assignment " + field);
            }
            if (!assignments.isEmpty()) layouts.add(List.copyOf(assignments.values()));
        }
        if (layouts.size() != 1) throw new IOException("Constructor layouts for " + type + ": " + layouts.size());
        return layouts.iterator().next();
    }

    public static Field field(Class<?> type, String label, Class<?> expected) throws NoSuchFieldException {
        var field = FIELDS.get(type).get(label);
        if (field == null || field.getType() != expected || Modifier.isStatic(field.getModifiers()))
            throw new NoSuchFieldException(type.getName() + "." + label);
        return field;
    }

    public static Method getter(Class<?> type, String label, Class<?> expected) throws ReflectiveOperationException {
        return getter(field(type, label, expected));
    }

    private record FieldKey(String name, String descriptor) {}

    // Keep only symbolic candidates. Recheck each requested method against the live host loader.
    private static final ClassValue<Map<FieldKey, List<String>>> GETTERS = new ClassValue<>() {
        @Override protected Map<FieldKey, List<String>> computeValue(Class<?> type) {
            var owner = type.getName().replace('.', '/');
            var candidates = new HashMap<FieldKey, List<String>>();
            try {
                for (var method : HostSymbols.methods(type)) {
                    int flags = method.flags().flagsMask();
                    var descriptor = method.methodType().stringValue();
                    if (!Modifier.isPublic(flags) || Modifier.isStatic(flags)
                            || !descriptor.startsWith("()") || descriptor.equals("()V") || method.code().isEmpty())
                        continue;
                    var code = HostSymbols.code(method);
                    if (code.size() == 3 && code.getFirst() instanceof LoadInstruction load && load.slot() == 0
                            && code.get(1) instanceof FieldInstruction read && read.opcode() == Opcode.GETFIELD
                            && read.owner().asInternalName().equals(owner) && read.type().equalsString(descriptor.substring(2))
                            && code.getLast() instanceof ReturnInstruction) {
                        var key = new FieldKey(read.name().stringValue(), read.type().stringValue());
                        candidates.computeIfAbsent(key, ignored -> new ArrayList<>()).add(method.methodName().stringValue());
                    }
                }
                return candidates;
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }
    };

    public static Method getter(Field field) throws ReflectiveOperationException {
        var type = field.getDeclaringClass();
        var key = new FieldKey(field.getName(), field.getType().descriptorString());
        try {
            var names = GETTERS.get(type).getOrDefault(key, List.of());
            if (names.size() != 1)
                throw new ReflectiveOperationException(field + " expected one match, found " + names.size());
            var method = Members.method(type.getClassLoader(), type.getName(), names.getFirst(), "()" + key.descriptor());
            if (Modifier.isStatic(method.getModifiers())) throw new NoSuchMethodException(method.toString());
            return method;
        } catch (UncheckedIOException error) {
            throw new ReflectiveOperationException(field.toString(), error.getCause());
        }
    }
}
