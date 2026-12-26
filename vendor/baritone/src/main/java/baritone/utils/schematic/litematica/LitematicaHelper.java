/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.utils.schematic.litematica;

import baritone.utils.schematic.format.defaults.LitematicaSchematic;
import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.data.DataManager;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.Mirror;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.gen.structure.template.PlacementSettings;
import net.minecraft.world.gen.structure.template.Template;

import java.io.File;

/**
 * Helper class that provides access or processes data related to Litmatica schematics.
 *
 * @author rycbar
 * @since 28.09.2022
 */
public final class LitematicaHelper {

    /**
     * @return if Litmatica is installed.
     */
    public static boolean isLitematicaPresent() {
        try {
            Class.forName(Litematica.class.getName());
            return true;
        } catch (ClassNotFoundException | NoClassDefFoundError ex) {
            return false;
        }
    }

    /**
     * @return if there are loaded schematics.
     */
    public static boolean hasLoadedSchematic() {
        return !DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().isEmpty();
    }

    /** Checks that the requested index still refers to a loaded placement. */
    public static boolean hasLoadedSchematic(int index) {
        return index >= 0 && index < DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().size();
    }

    /**
     * @param i index of the Schematic in the schematic placement list.
     * @return the name of the requested schematic.
     */
    public static String getName(int i) {
        return DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().get(i).getName();
    }

    /**
     * @param i index of the Schematic in the schematic placement list.
     * @return the world coordinates of the schematic origin. This can but does not have to be the minimum corner.
     */
    public static Vec3i getOrigin(int i) {
        return DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().get(i).getOrigin();
    }

    /**
     * @param i index of the Schematic in the schematic placement list.
     * @return Filepath of the schematic file.
     */
    public static File getSchematicFile(int i) {
        return DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().get(i).getSchematicFile();
    }

    /**
     * @param i index of the Schematic in the schematic placement list.
     * @return rotation of the schematic placement.
     */
    public static Rotation getRotation(int i) {
        return DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().get(i).getRotation();
    }

    /**
     * @param i index of the Schematic in the schematic placement list.
     * @return the mirroring of the schematic placement.
     */
    public static Mirror getMirror(int i) {
        return DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().get(i).getMirror();
    }

    /**
     * @param schematic original schematic.
     * @param i         index of the Schematic in the schematic placement list.
     * @return the minimum corner coordinates of the schematic, after the original schematic got rotated and mirrored.
     */
    public static Vec3i getCorrectedOrigin(LitematicaSchematic schematic, int i) {
        return transformedOrigin(getOrigin(i), schematic.getOffsetMinCorner(),
                new Vec3i(schematic.getX(), schematic.getY(), schematic.getZ()), getMirror(i), getRotation(i));
    }

    static Vec3i transformedOrigin(Vec3i origin, Vec3i min, Vec3i size, Mirror mirror, Rotation rotation) {
        PlacementSettings transform = new PlacementSettings().setMirror(mirror).setRotation(rotation);
        BlockPos first = Template.transformedBlockPos(transform, new BlockPos(min));
        BlockPos opposite = Template.transformedBlockPos(transform, new BlockPos(min).add(
                size.getX() - 1, size.getY() - 1, size.getZ() - 1));
        return new Vec3i(origin.getX() + Math.min(first.getX(), opposite.getX()),
                origin.getY() + Math.min(first.getY(), opposite.getY()),
                origin.getZ() + Math.min(first.getZ(), opposite.getZ()));
    }

    /**
     * @param in     the xyz offsets of the block relative to the schematic minimum corner.
     * @param sizeX  size of the schematic in the x-axis direction.
     * @param sizeZ  size of the schematic in the z-axis direction.
     * @param mirror the mirroring of the schematic placement.
     * @return the corresponding xyz coordinates after mirroring them according to the given mirroring.
     */
    public static Vec3i doMirroring(Vec3i in, int sizeX, int sizeZ, Mirror mirror) {
        int xOut = in.getX();
        int zOut = in.getZ();
        if (mirror == Mirror.LEFT_RIGHT) {
            zOut = sizeZ - in.getZ();
        } else if (mirror == Mirror.FRONT_BACK) {
            xOut = sizeX - in.getX();
        }
        return new Vec3i(xOut, in.getY(), zOut);
    }

    /**
     * @param in    the xyz offsets of the block relative to the schematic minimum corner.
     * @param sizeX size of the schematic in the x-axis direction.
     * @param sizeZ size of the schematic in the z-axis direction.
     * @return the corresponding xyz coordinates after rotation them 90° clockwise.
     */
    public static Vec3i rotate(Vec3i in, int sizeX, int sizeZ) {
        return new Vec3i(sizeX - (sizeX - sizeZ) - in.getZ(), in.getY(), in.getX());
    }

    /**
     * IDFK this just grew and it somehow works. If you understand how, pls tell me.
     *
     * @param schemIn give in the original schematic.
     * @param i       index of the Schematic in the schematic placement list.
     * @return get it out rotated and mirrored.
     */
    public static LitematicaSchematic blackMagicFuckery(LitematicaSchematic schemIn, int i) {
        Rotation rotation = getRotation(i);
        Mirror mirror = getMirror(i);
        int quarterTurns = rotation.ordinal();
        LitematicaSchematic tempSchem = schemIn.getCopy(quarterTurns % 2 == 1);
        for (int yCounter = 0; yCounter < schemIn.getY(); yCounter++) {
            for (int zCounter = 0; zCounter < schemIn.getZ(); zCounter++) {
                for (int xCounter = 0; xCounter < schemIn.getX(); xCounter++) {
                    Vec3i xyzHolder = new Vec3i(xCounter, yCounter, zCounter);
                    xyzHolder = LitematicaHelper.doMirroring(xyzHolder, schemIn.getX() - 1, schemIn.getZ() - 1, mirror);
                    for (int turns = 0; turns < quarterTurns; turns++) {
                        if ((turns % 2) == 0) {
                            xyzHolder = LitematicaHelper.rotate(xyzHolder, schemIn.getX() - 1, schemIn.getZ() - 1);
                        } else {
                            xyzHolder = LitematicaHelper.rotate(xyzHolder, schemIn.getZ() - 1, schemIn.getX() - 1);
                        }
                    }
                    IBlockState state = schemIn.getDirect(xCounter, yCounter, zCounter);
                    if (state != null) {
                        state = state.withMirror(mirror).withRotation(rotation);
                    }
                    tempSchem.setDirect(xyzHolder.getX(), xyzHolder.getY(), xyzHolder.getZ(), state);
                }
            }
        }
        return tempSchem;
    }
}
