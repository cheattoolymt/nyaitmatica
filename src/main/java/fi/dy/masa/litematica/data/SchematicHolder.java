package fi.dy.masa.litematica.data;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;
import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.util.FileType;
import fi.dy.masa.litematica.util.WorldUtils;

public class SchematicHolder
{
    private static final SchematicHolder INSTANCE = new SchematicHolder();
    private final List<LitematicaSchematic> schematics = new ArrayList<>();

    public static SchematicHolder getInstance()
    {
        return INSTANCE;
    }

    public void clearLoadedSchematics()
    {
        this.schematics.clear();
    }

    public List<LitematicaSchematic> getAllOf(File file)
    {
        List<LitematicaSchematic> list = new ArrayList<>();

        for (LitematicaSchematic schematic : this.schematics)
        {
            if (file.equals(schematic.getFile()))
            {
                list.add(schematic);
            }
        }

        return list;
    }

    @Nullable
    public LitematicaSchematic getOrLoad(File file)
    {
        for (LitematicaSchematic schematic : this.schematics)
        {
            if (file.equals(schematic.getSourceFile()))
            {
                return schematic;
            }
        }

        LitematicaSchematic schematic;
        FileType type = FileType.fromFile(file);
        if (type == FileType.VANILLA_STRUCTURE)
        {
            schematic = WorldUtils.convertStructureToLitematicaSchematic(file.getParentFile(), file.getName(), false,
                    message -> Litematica.logger.warn("Could not restore '{}': {}", file, message));
        }
        else if (type == FileType.SCHEMATICA_SCHEMATIC)
        {
            schematic = WorldUtils.convertSchematicaSchematicToLitematicaSchematic(file.getParentFile(), file.getName(), false,
                    message -> Litematica.logger.warn("Could not restore '{}': {}", file, message));
        }
        else
        {
            schematic = LitematicaSchematic.createFromFile(file.getParentFile(), file.getName());
        }

        if (schematic != null)
        {
            this.schematics.add(schematic);
        }

        return schematic;
    }

    public void addSchematic(LitematicaSchematic schematic, boolean allowDuplicates)
    {
        if (allowDuplicates || this.schematics.contains(schematic) == false)
        {
            if (allowDuplicates == false && schematic.getFile() != null)
            {
                for (LitematicaSchematic tmp : this.schematics)
                {
                    if (schematic.getFile().equals(tmp.getFile()))
                    {
                        return;
                    }
                }
            }

            this.schematics.add(schematic);
        }
    }

    public boolean removeSchematic(LitematicaSchematic schematic)
    {
        if (this.schematics.remove(schematic))
        {
            DataManager.getSchematicPlacementManager().removeAllPlacementsOfSchematic(schematic);
            return true;
        }

        return false;
    }

    public Collection<LitematicaSchematic> getAllSchematics()
    {
        return this.schematics;
    }
}
