package dev.loranaaurelia.lmt;

import static dev.loranaaurelia.lmt.Routes.*;

import java.util.List;

/** Optional codec only. Never write Waypointer's shared active configuration. */
final class Waypointer {
  static Route remove(Route original, int one) throws ReflectiveOperationException {
    Route changed = original.remove(one);
    check(original.wp() != null, "缺少 WP 原码");
    Class<?> codec;
    try {
      codec = Class.forName("com.babbur.waypointer.codec.WaypointCodec");
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("编辑 WP 交换文件需要安装兼容的 Waypointer");
    }
    var decode = codec.getMethod("decode", String.class);
    var groups = (List<?>) decode.invoke(null, original.wp());
    check(groups.size() == 1, "只处理单组有序路线");
    Object group = groups.getFirst();
    group.getClass().getMethod("remove", int.class).invoke(group, one - 1);
    Class<?> options = Class.forName(codec.getName() + "$Options");
    String text =
        (String)
            codec
                .getMethod("encode", List.class, options)
                .invoke(null, groups, options.getField("FULL_FIDELITY").get(null));
    var roundtrip = ((List<?>) decode.invoke(null, text)).getFirst();
    Class<?> g = roundtrip.getClass();
    check((int) g.getMethod("size").invoke(roundtrip) == changed.pads().size(), "WP 站数不符");
    for (int i = 0; i < changed.pads().size(); i++) {
      Object point = g.getMethod("get", int.class).invoke(roundtrip, i);
      Pad expected = changed.pads().get(i);
      check(
          coord(point, "x") == expected.x()
              && coord(point, "y") == expected.y()
              && coord(point, "z") == expected.z(),
          "WP 坐标不符");
    }
    return new Route(
        changed.code(), changed.id(), changed.pads(), changed.ores(), text, changed.source());
  }

  static double coord(Object p, String axis) throws ReflectiveOperationException {
    return ((Number) p.getClass().getMethod(axis).invoke(p)).doubleValue();
  }
}
