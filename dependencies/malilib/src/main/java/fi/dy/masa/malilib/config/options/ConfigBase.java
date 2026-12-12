package fi.dy.masa.malilib.config.options;

import javax.annotation.Nullable;
import fi.dy.masa.malilib.config.ConfigType;
import fi.dy.masa.malilib.interfaces.IValueChangeCallback;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.client.resources.I18n;

public abstract class ConfigBase<T extends IConfigBase> implements IConfigBase, IConfigResettable, IConfigNotifiable<T>
{
    private final ConfigType type;
    private final String name;
    private final String prettyName;
    private String comment;
    private String modName = "";
    @Nullable
    private String localizationKey;
    @Nullable
    private IValueChangeCallback<T> callback;

    public ConfigBase(ConfigType type, String name, String comment)
    {
        this(type, name, comment, name);
    }

    public ConfigBase(ConfigType type, String name, String comment, String prettyName)
    {
        this.type = type;
        this.name = name;
        this.prettyName = prettyName;
        this.comment = comment;
    }

    @Override
    public ConfigType getType()
    {
        return this.type;
    }

    @Override
    public String getName()
    {
        return this.name;
    }

    @Override
    public String getPrettyName()
    {
        return this.getLocalizedText("", this.prettyName);
    }

    @Override
    @Nullable
    public String getComment()
    {
        return this.getLocalizedText(".comment", this.comment);
    }

    @Override
    public String getConfigGuiDisplayName()
    {
        return this.getLocalizedText("", this.name);
    }

    public void setLocalizationKey(String key)
    {
        this.localizationKey = key;
    }

    private String getLocalizedText(String suffix, String fallback)
    {
        if (this.localizationKey != null)
        {
            String key = this.localizationKey + suffix;
            if (I18n.hasKey(key))
            {
                return StringUtils.translate(key);
            }
        }
        return StringUtils.translate(fallback);
    }

    public void setComment(String comment)
    {
        this.comment = comment;
    }

    @Override
    public String getModName()
    {
        return this.modName;
    }

    @Override
    public void setModName(String modName)
    {
        this.modName = modName;
    }

    @Override
    public void setValueChangeCallback(IValueChangeCallback<T> callback)
    {
        this.callback = callback;
    }

    @SuppressWarnings("unchecked")
    @Override
    public void onValueChanged()
    {
        if (this.callback != null)
        {
            this.callback.onValueChanged((T) this);
        }
    }
}
