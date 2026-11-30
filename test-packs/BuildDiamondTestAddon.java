import java.lang.classfile.*;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.constant.*;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Assemble the community runtime and the reviewed assets for Hytale 0.8. Requires JDK 25. */
class BuildDiamondTestAddon {
    static final ClassDesc SERVER = ClassDesc.of("com.hypixel.hytale.server.core.HytaleServer");
    static final ClassDesc SCHEDULER = ClassDesc.of("java.util.concurrent.ScheduledExecutorService");

    static byte[] adapt(byte[] bytes) {
        var cf = ClassFile.of();
        var model = cf.parse(bytes);
        boolean cameraClass = model.thisClass().asInternalName().equals("dev/diamondui/DialogueCamSystem");
        boolean[] afterCameraSetting = {false};
        int[] changed = {0};
        CodeTransform scheduler = (code, element) -> {
            // Only bypass the style check immediately after dialogueCam. Keep the master
            // camera switch, player/page checks and the separate animation style check.
            if (cameraClass && element instanceof FieldInstruction setting
                    && setting.owner().asInternalName().equals("dev/diamondui/Config")
                    && setting.name().equalsString("dialogueCam")) {
                afterCameraSetting[0] = true;
            } else if (afterCameraSetting[0] && element instanceof java.lang.classfile.instruction.LoadInstruction load
                    && load.slot() == 8 && load.typeKind() == TypeKind.INT) {
                code.iconst_1();
                afterCameraSetting[0] = false;
                changed[0]++;
                return;
            } else if (afterCameraSetting[0] && element instanceof Instruction i && i.opcode() != Opcode.IFEQ) {
                throw new IllegalStateException("Unexpected camera gate in supplied addon");
            }
            if (element instanceof FieldInstruction f && f.opcode() == Opcode.GETSTATIC
                    && f.owner().asSymbol().equals(SERVER) && f.name().equalsString("SCHEDULED_EXECUTOR")
                    && f.typeSymbol().equals(SCHEDULER)) {
                code.invokestatic(SERVER, "get", MethodTypeDesc.of(SERVER));
                code.invokevirtual(SERVER, "getTaskScheduler", MethodTypeDesc.of(SCHEDULER));
            } else code.with(element);
        };
        var transform = ClassTransform.transformingMethodBodies(scheduler);
        if (model.thisClass().asInternalName().equals("dev/diamondui/Config")) {
            // Enable face framing by default while respecting saved preferences.
            transform = transform.andThen(ClassTransform.transformingMethodBodies(
                    method -> method.methodName().equalsString("<init>"), (code, element) -> {
                        if (element instanceof FieldInstruction f && f.opcode() == Opcode.PUTFIELD
                                && f.name().equalsString("dialogueFaceNpc")) code.pop().iconst_1();
                        code.with(element);
                    }));
        }
        if (model.thisClass().asInternalName().equals("dev/diamondui/InfoHud")) {
            // Delayed Diamond-only animation packets may still be queued after a switch to Classic.
            transform = transform.andThen(ClassTransform.transformingMethodBodies(
                    method -> method.methodName().equalsString("send"), CodeTransform.ofStateful(() -> new CodeTransform() {
                        boolean first = true;
                        public void accept(CodeBuilder code, CodeElement element) {
                            if (first) {
                                first = false;
                                var active = code.newLabel();
                                var player = ClassDesc.of("com.hypixel.hytale.server.core.universe.PlayerRef");
                                code.aload(0).invokestatic(ClassDesc.of("dev.diamondui.Switches"), "diamond",
                                        MethodTypeDesc.of(ConstantDescs.CD_boolean, player)).ifne(active).return_().labelBinding(active);
                            }
                            code.with(element);
                        }
                    })));
        }
        int[] targets = {0};
        if (cameraClass) {
            var modelType = ClassDesc.of("com.hypixel.hytale.server.core.asset.type.model.config.Model");
            var eyeHeight = MethodTypeDesc.of(ConstantDescs.CD_float,
                    ClassDesc.of("com.hypixel.hytale.component.Ref"),
                    ClassDesc.of("com.hypixel.hytale.component.ComponentAccessor"));
            transform = transform.andThen(ClassTransform.transformingMethodBodies(
                    method -> method.methodName().equalsString("run"), (code, element) -> {
                        if (element instanceof java.lang.classfile.instruction.InvokeInstruction call
                                && call.owner().asSymbol().equals(modelType)
                                && call.name().equalsString("getEyeHeight") && call.type().equalsString("()F")) {
                            // In this addon version slot 11 is the speaker and slot 4 is its store.
                            code.aload(11).aload(4).invokevirtual(modelType, "getEyeHeight", eyeHeight);
                            // Aim just below eye level so the face sits higher above the dialogue overlay.
                            code.loadConstant(0.94f).fmul();
                            targets[0]++;
                        } else code.with(element);
                    }));
        }
        var result = cf.transformClass(model, transform);
        if (cameraClass && targets[0] != 1) throw new IllegalStateException("Expected one speaker eye-height lookup");
        if (cameraClass && changed[0] != 1) throw new IllegalStateException("Expected exactly one camera style gate");
        return result;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("Expected original addon jar, reviewed pack directory, new output jar, and compiled runtime adapter directory");
        Path pack = Path.of(args[1]);
        Path adapters = Path.of(args[3]);
        if (!Files.isRegularFile(adapters.resolve("dev/diamondui/DiamondUiPlugin.class"))
                || !Files.isRegularFile(adapters.resolve("dev/diamondui/DuiCommand.class")))
            throw new IllegalArgumentException("Compile the two test-packs/runtime adapters first");
        try (var source = new ZipFile(args[0]);
             var out = new ZipOutputStream(Files.newOutputStream(Path.of(args[2]), StandardOpenOption.CREATE_NEW))) {
            for (var e : Collections.list(source.entries())) {
                if (e.isDirectory() || e.getName().startsWith("Common/")) continue;
                byte[] bytes;
                try (var in = source.getInputStream(e)) { bytes = in.readAllBytes(); }
                out.putNextEntry(new ZipEntry(e.getName()));
                if (e.getName().equals("dev/diamondui/DiamondUiPlugin.class") || e.getName().equals("dev/diamondui/DuiCommand.class")) {
                    Files.copy(adapters.resolve(e.getName()), out);
                } else out.write(e.getName().endsWith(".class") ? adapt(bytes) : bytes);
                out.closeEntry();
            }
            for (String credit : List.of("CREDITS-audio.txt", "CREDITS-design.txt")) {
                out.putNextEntry(new ZipEntry(credit));
                Files.copy(pack.resolve(credit), out);
                out.closeEntry();
            }
            try (var paths = Files.walk(pack.resolve("Common"))) {
                for (var p : paths.filter(Files::isRegularFile).toList()) {
                    out.putNextEntry(new ZipEntry(pack.relativize(p).toString().replace(File.separatorChar, '/')));
                    Files.copy(p, out);
                    out.closeEntry();
                }
            }
        }
    }
}
