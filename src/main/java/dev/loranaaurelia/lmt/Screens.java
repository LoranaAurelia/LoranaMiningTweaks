package dev.loranaaurelia.lmt;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;

/** Resolve the screen owner once. Only the location of these two accessors differs. */
final class Screens {
  private record Access(MethodHandle read, MethodHandle show) {}

  private static final Access ACCESS = resolve();

  private static Access resolve() {
    var lookup = MethodHandles.publicLookup();
    var setter = MethodType.methodType(void.class, Screen.class);
    try {
      try {
        // 26.2 and 26.3 moved screen management to Minecraft.gui.
        var gui = lookup.findGetter(Minecraft.class, "gui", Gui.class);
        var read = lookup.findVirtual(Gui.class, "screen", MethodType.methodType(Screen.class));
        var show = lookup.findVirtual(Gui.class, "setScreen", setter);
        return new Access(
            MethodHandles.filterArguments(read, 0, gui),
            MethodHandles.filterArguments(show, 0, gui));
      } catch (NoSuchMethodException | NoSuchFieldException legacy) {
        return new Access(
            lookup.findGetter(Minecraft.class, "screen", Screen.class),
            lookup.findVirtual(Minecraft.class, "setScreen", setter));
      }
    } catch (ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  static Screen get() {
    try {
      return (Screen) ACCESS.read.invokeExact(Minecraft.getInstance());
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable e) {
      throw new IllegalStateException("Cannot read the active Minecraft screen", e);
    }
  }

  static void show(Screen screen) {
    try {
      ACCESS.show.invokeExact(Minecraft.getInstance(), screen);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable e) {
      throw new IllegalStateException("Cannot change the active Minecraft screen", e);
    }
  }
}
