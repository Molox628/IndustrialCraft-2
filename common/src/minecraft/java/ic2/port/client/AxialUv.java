package ic2.port.client;

import com.mojang.math.Quadrant;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.block.dispatch.BlockModelRotation;
import net.minecraft.client.renderer.block.dispatch.ModelState;
import net.minecraft.client.resources.model.cuboid.CuboidFace;
import net.minecraft.client.resources.model.cuboid.CuboidRotation;
import net.minecraft.core.Direction;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** The cable and pipe sprites are projected on block axes, including rotated multipart sections. */
public final class AxialUv {
    private AxialUv() {}

    // Only the built-in world geometry requests this projection. A pack can replace the geometry,
    // supply explicit UVs or rotate its own faces. Texture-only replacements keep the projection.
    public static boolean enabled(CuboidFace face, ModelState state, CuboidRotation rotation) {
        String key = face.texture();
        return ("#ic2_axis_wire".equals(key) || "#ic2_axis_wall".equals(key) || "#ic2_axis_end".equals(key))
                && face.uvs() == null && face.rotation() == Quadrant.R0 && rotation == null
                && state instanceof BlockModelRotation;
    }

    private static boolean swapped(Direction side, Direction world, Matrix4fc transform) {
        Direction vertical = side.getAxis() == Direction.Axis.Y ? Direction.SOUTH : Direction.UP;
        Direction.Axis u = world.getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        return Direction.rotate(transform, vertical).getAxis() == u;
    }

    public static Quadrant rotation(Direction side, ModelState state) {
        var matrix = state.transformation().getMatrix();
        return swapped(side, Direction.rotate(matrix, side), matrix) ? Quadrant.R90 : Quadrant.R0;
    }

    private static Vector3f corner(Direction side, int index, Vector3fc from, Vector3fc to, Matrix4fc matrix) {
        var v = FaceInfo.fromFacing(side).getVertexInfo(index).select(from, to);
        return matrix.transformPosition(v.sub(8, 8, 8)).add(8, 8, 8);
    }

    public static CuboidFace.UVs project(Vector3fc from, Vector3fc to, Direction side, ModelState state) {
        var matrix = state.transformation().getMatrix();
        Direction world = Direction.rotate(matrix, side);
        // Select the corners that will sample UV vertices 0 and 2 after face rotation.
        int first = swapped(side, world, matrix) ? 3 : 0;
        var a = corner(side, first, from, to, matrix);
        var b = corner(side, first ^ 2, from, to, matrix);
        return switch (world.getAxis()) {
            case X -> new CuboidFace.UVs(a.z, a.y, b.z, b.y);
            case Y -> new CuboidFace.UVs(a.x, a.z, b.x, b.z);
            case Z -> new CuboidFace.UVs(a.x, a.y, b.x, b.y);
        };
    }
}
