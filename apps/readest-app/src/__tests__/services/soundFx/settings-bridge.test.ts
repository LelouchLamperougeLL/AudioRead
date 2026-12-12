// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  DEFAULT_SOUND_SETTINGS,
  getSoundSettings,
  setSoundSettings,
  type SoundSettings,
} from '@/services/soundFx';
import { installSoundSettingsBridge, saveSoundSettings } from '@/services/soundFx/settingsBridge';
import { useSettingsStore } from '@/store/settingsStore';
import type { SystemSettings } from '@/types/settings';

const commute: SoundSettings = {
  ...DEFAULT_SOUND_SETTINGS,
  eqPreset: 'commute',
  leveler: true,
  boostDb: 3.5,
};

let uninstall: () => void;

beforeEach(() => {
  setSoundSettings(DEFAULT_SOUND_SETTINGS);
  useSettingsStore.setState({ settings: {} as SystemSettings });
  uninstall = installSoundSettingsBridge();
});

afterEach(() => {
  uninstall();
  setSoundSettings(DEFAULT_SOUND_SETTINGS);
});

describe('installSoundSettingsBridge', () => {
  it('pushes a settings-store change into the soundFx store', () => {
    useSettingsStore.getState().setSettings({ soundSettings: commute } as SystemSettings);
    expect(getSoundSettings().eqPreset).toBe('commute');
    expect(getSoundSettings().boostDb).toBe(3.5);
  });

  it('falls back to the defaults when the file has no sound settings', () => {
    useSettingsStore.getState().setSettings({ soundSettings: commute } as SystemSettings);
    useSettingsStore.getState().setSettings({} as SystemSettings);
    expect(getSoundSettings()).toEqual(DEFAULT_SOUND_SETTINGS);
  });

  it('normalizes a damaged value instead of trusting it', () => {
    useSettingsStore.getState().setSettings({
      soundSettings: { eqPreset: 'nope', boostDb: 99 },
    } as unknown as SystemSettings);
    expect(getSoundSettings().eqPreset).toBe('off');
    expect(getSoundSettings().boostDb).toBe(15);
  });

  it('pushes what is already in the settings store when it installs', () => {
    uninstall();
    setSoundSettings(DEFAULT_SOUND_SETTINGS);
    useSettingsStore.setState({ settings: { soundSettings: commute } as SystemSettings });
    uninstall = installSoundSettingsBridge();
    expect(getSoundSettings().eqPreset).toBe('commute');
  });

  it('is idempotent: a second install subscribes nothing new', () => {
    const subscribe = vi.spyOn(useSettingsStore, 'subscribe');
    installSoundSettingsBridge();
    installSoundSettingsBridge();
    expect(subscribe).not.toHaveBeenCalled();
    subscribe.mockRestore();
  });
});

describe('saveSoundSettings', () => {
  it('writes the settings store and persists through saveSettings', async () => {
    const saveSettings = vi.fn().mockResolvedValue(undefined);
    useSettingsStore.setState({ saveSettings });
    await saveSoundSettings(commute);
    expect(useSettingsStore.getState().settings.soundSettings).toEqual(commute);
    expect(saveSettings).toHaveBeenCalledTimes(1);
    const persisted = saveSettings.mock.calls[0]![1] as SystemSettings;
    expect(persisted.soundSettings).toEqual(commute);
    expect(getSoundSettings().eqPreset).toBe('commute');
  });
});
