package dev.loranaaurelia.lmt;

import static java.lang.constant.ConstantDescs.*;

import java.lang.classfile.*;
import java.lang.constant.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Run only the four real accessors in an isolated fixture. No third-party startup or network. */
public class MelodyCheck {
  public static void main(String[] args) throws Exception {
    String name = "xyz.Melody.Modules.features.Mining.AutoGemstones";
    String path = name.replace('.', '/') + ".class";
    var type = ClassDesc.of(name);
    var list = ClassDesc.of("java.util.ArrayList");
    var cf = ClassFile.of();
    try (var zip = new ZipFile(args[0])) {
      var original = cf.parse(zip.getInputStream(zip.getEntry(path)).readAllBytes());
      byte[] fixture =
          cf.build(
              type,
              b -> {
                b.withFlags(ClassFile.ACC_PUBLIC);
                b.withField("a", type, ClassFile.ACC_STATIC | ClassFile.ACC_PUBLIC);
                b.withField("b", list, ClassFile.ACC_PUBLIC);
                b.withField("d", CD_boolean, ClassFile.ACC_PUBLIC);
                b.withMethodBody(
                    "<init>",
                    MethodTypeDesc.of(CD_void),
                    ClassFile.ACC_PUBLIC,
                    c ->
                        c.aload(0)
                            .invokespecial(CD_Object, "<init>", MethodTypeDesc.of(CD_void))
                            .return_());
                for (var m : original.methods()) {
                  String key = m.methodName().stringValue() + m.methodType().stringValue();
                  if (List.of(
                          "a()" + type.descriptorString(),
                          "b()Ljava/util/ArrayList;",
                          "c()Ljava/util/ArrayList;",
                          "c()Z")
                      .contains(key)) b.with(m);
                }
              });
      Path f = Path.of(args[1], path);
      Files.createDirectories(f.getParent());
      Files.write(f, fixture, StandardOpenOption.CREATE_NEW);
    }
    var c = Class.forName(name);
    var module = c.getConstructor().newInstance();
    c.getField("a").set(null, module);
    c.getField("b").set(module, new ArrayList<>());
    var a = Melody.access();
    if (a.running()) throw new AssertionError();
    var pts = Melody.parse("100:63:200%101:64:201%");
    Melody.replace(a.points(), List.of(), pts);
    if (!Melody.access().points().equals(pts)) throw new AssertionError();
    c.getField("d").setBoolean(module, true);
    if (!Melody.access().running()) throw new AssertionError();
    Melody.replace(a.points(), pts, List.of());
    if (!Melody.access().points().isEmpty()) throw new AssertionError();
    System.out.println("PASS accessor read, ordered load, active state and clear");
  }
}
