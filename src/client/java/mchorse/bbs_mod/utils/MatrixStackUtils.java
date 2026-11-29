package mchorse.bbs_mod.utils;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.VertexSorter;
import mchorse.bbs_mod.utils.joml.Vectors;
import mchorse.bbs_mod.utils.pose.Transform;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class MatrixStackUtils
{
    private static Matrix3f normal = new Matrix3f();

    private static final int MATRIX_STACK_DEPTH = 8;
    private static final Matrix4f[] oldProjections = new Matrix4f[MATRIX_STACK_DEPTH];
    private static final Matrix4f[] oldMVs = new Matrix4f[MATRIX_STACK_DEPTH];
    private static final Matrix3f[] oldInverses = new Matrix3f[MATRIX_STACK_DEPTH];
    private static final VertexSorter[] oldSorters = new VertexSorter[MATRIX_STACK_DEPTH];
    private static int matrixStackTop = 0;

    static
    {
        for (int i = 0; i < MATRIX_STACK_DEPTH; i++)
        {
            oldProjections[i] = new Matrix4f();
            oldMVs[i] = new Matrix4f();
            oldInverses[i] = new Matrix3f();
        }
    }

    private static Matrix4f oldProjection = oldProjections[0];
    private static Matrix4f oldMV = oldMVs[0];
    private static Matrix3f oldInverse = oldInverses[0];

    public static void scaleStack(MatrixStack stack, float x, float y, float z)
    {
        if (x == 1F && y == 1F && z == 1F)
        {
            return;
        }

        stack.peek().getPositionMatrix().scale(x, y, z);

        if (x < 0F || y < 0F || z < 0F)
        {
            stack.peek().getNormalMatrix().scale(x < 0F ? -1F : 1F, y < 0F ? -1F : 1F, z < 0F ? -1F : 1F);
        }
    }

    /**
     * Put the render system on an identity model-view for a 3D pass drawn inside the UI, remembering
     * the UI's matrices for {@link #restoreMatrices()}.
     *
     * <p>The identity is left ON the model-view stack until the restore, so the stack's top and the
     * applied matrix agree throughout the pass. They used to diverge (the identity was popped right
     * after being applied), and any vanilla render layer with a layering phase — armor's
     * {@code VIEW_OFFSET_Z_LAYERING} — does {@code push / scale / applyModelViewMatrix / pop /
     * applyModelViewMatrix}: it drew itself with the UI's matrix instead of the identity, and left
     * that matrix applied, so everything vanilla drew after it in the pass (gizmo handles, the pick
     * stencil, more armor) landed off screen. Every caller pairs the two calls, so the extra level
     * is balanced.</p>
     */
    public static void cacheMatrices()
    {
        int slot = Math.min(matrixStackTop, MATRIX_STACK_DEPTH - 1);
        matrixStackTop += 1;

        /* Cache the global stuff */
        oldProjections[slot].set(RenderSystem.getProjectionMatrix());
        oldMVs[slot].set(RenderSystem.getModelViewMatrix());
        oldInverses[slot].set(RenderSystem.getInverseViewRotationMatrix());
        oldSorters[slot] = RenderSystem.getVertexSorting();

        MatrixStack renderStack = RenderSystem.getModelViewStack();

        renderStack.push();
        renderStack.loadIdentity();
        RenderSystem.applyModelViewMatrix();
    }

    public static void restoreMatrices()
    {
        if (matrixStackTop > 0)
        {
            matrixStackTop -= 1;
        }

        int slot = Math.min(matrixStackTop, MATRIX_STACK_DEPTH - 1);
        VertexSorter sorter = oldSorters[slot] != null ? oldSorters[slot] : VertexSorter.BY_Z;

        /* Return back to saved projection */
        RenderSystem.setProjectionMatrix(oldProjections[slot], sorter);
        RenderSystem.setInverseViewRotationMatrix(oldInverses[slot]);

        MatrixStack renderStack = RenderSystem.getModelViewStack();

        renderStack.pop();

        /* The UI's applied matrix isn't necessarily the stack's top (the UI sets it on its own), so
         * it goes back through a temporary level rather than a plain apply of the top. */
        renderStack.push();
        renderStack.loadIdentity();
        MatrixStackUtils.multiply(renderStack, oldMVs[slot]);
        RenderSystem.applyModelViewMatrix();
        renderStack.pop();
    }

    public static void applyTransform(MatrixStack stack, Transform transform)
    {
        if (transform.translate.x != 0F || transform.translate.y != 0F || transform.translate.z != 0F)
        {
            stack.translate(transform.translate.x, transform.translate.y, transform.translate.z);
        }

        if (transform.rotationMode == Transform.RotationMode.QUATERNION)
        {
            if (transform.quat.x != 0F || transform.quat.y != 0F || transform.quat.z != 0F)
            {
                stack.multiply(transform.quat);
            }
        }
        else if (transform.rotate.x != 0F || transform.rotate.y != 0F || transform.rotate.z != 0F)
        {
            stack.multiply(transform.createRotation());
        }

        scaleStack(stack, transform.scale.x, transform.scale.y, transform.scale.z);
    }

    public static void multiply(MatrixStack stack, Matrix4f matrix)
    {
        normal.set(matrix);
        normal.getScale(Vectors.TEMP_3F);

        Vectors.TEMP_3F.x = Vectors.TEMP_3F.x == 0F ? 0F : 1F / Vectors.TEMP_3F.x;
        Vectors.TEMP_3F.y = Vectors.TEMP_3F.y == 0F ? 0F : 1F / Vectors.TEMP_3F.y;
        Vectors.TEMP_3F.z = Vectors.TEMP_3F.z == 0F ? 0F : 1F / Vectors.TEMP_3F.z;

        normal.scale(Vectors.TEMP_3F);

        stack.peek().getPositionMatrix().mul(matrix);
        stack.peek().getNormalMatrix().mul(normal);
    }

    public static void scaleBack(MatrixStack matrices)
    {
        Matrix4f position = matrices.peek().getPositionMatrix();

        float scaleX = (float) Math.sqrt(position.m00() * position.m00() + position.m10() * position.m10() + position.m20() * position.m20());
        float scaleY = (float) Math.sqrt(position.m01() * position.m01() + position.m11() * position.m11() + position.m21() * position.m21());
        float scaleZ = (float) Math.sqrt(position.m02() * position.m02() + position.m12() * position.m12() + position.m22() * position.m22());

        float max = Math.max(scaleX, Math.max(scaleY, scaleZ));

        position.m00(position.m00() / max);
        position.m10(position.m10() / max);
        position.m20(position.m20() / max);

        position.m01(position.m01() / max);
        position.m11(position.m11() / max);
        position.m21(position.m21() / max);

        position.m02(position.m02() / max);
        position.m12(position.m12() / max);
        position.m22(position.m22() / max);
    }

    public static Matrix4f stripScale(Matrix4f matrix)
    {
        Matrix4f m = new Matrix4f(matrix);

        float sx = (float) Math.sqrt(m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02());
        float sy = (float) Math.sqrt(m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12());
        float sz = (float) Math.sqrt(m.m20() * m.m20() + m.m21() * m.m21() + m.m22() * m.m22());

        if (sx != 0F)
        {
            m.m00(m.m00() / sx);
            m.m01(m.m01() / sx);
            m.m02(m.m02() / sx);
        }

        if (sy != 0F)
        {
            m.m10(m.m10() / sy);
            m.m11(m.m11() / sy);
            m.m12(m.m12() / sy);
        }

        if (sz != 0F)
        {
            m.m20(m.m20() / sz);
            m.m21(m.m21() / sz);
            m.m22(m.m22() / sz);
        }

        return m;
    }
}
