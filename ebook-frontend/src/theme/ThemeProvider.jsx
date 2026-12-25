import { ConfigProvider, theme } from "antd";
import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";

const STORAGE_KEY = "ebook-theme";
const ThemeModeContext = createContext({
  mode: "light",
  isDark: false,
  toggleTheme: () => {},
  setMode: () => {}
});

function readInitialMode() {
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY);
    if (saved === "dark" || saved === "light") {
      return saved;
    }
  } catch {
    // 忽略存储读取异常，回退浅色模式。
  }
  return "light";
}

function buildAntdTheme(mode) {
  const isDark = mode === "dark";
  return {
    algorithm: isDark ? theme.darkAlgorithm : theme.defaultAlgorithm,
    token: {
      colorPrimary: isDark ? "#f4f4f5" : "#111111",
      colorLink: isDark ? "#60a5fa" : "#2563eb",
      colorLinkHover: isDark ? "#93c5fd" : "#1d4ed8",
      colorInfo: isDark ? "#60a5fa" : "#2563eb",
      colorSuccess: isDark ? "#4ade80" : "#16a34a",
      colorWarning: isDark ? "#fbbf24" : "#d97706",
      colorError: isDark ? "#f87171" : "#dc2626",
      colorText: isDark ? "#f4f4f5" : "#111111",
      colorTextSecondary: isDark ? "#a1a1aa" : "#52525b",
      colorTextTertiary: "#71717a",
      colorBgLayout: isDark ? "#0c0c0e" : "#f7f7f8",
      colorBgContainer: isDark ? "#141417" : "#ffffff",
      colorBgElevated: isDark ? "#1c1c21" : "#ffffff",
      colorBorder: isDark ? "#27272c" : "#e4e4e7",
      colorBorderSecondary: isDark ? "#27272c" : "#e4e4e7",
      borderRadius: 2,
      borderRadiusLG: 2,
      borderRadiusSM: 2,
      borderRadiusXS: 2,
      boxShadow: "none",
      boxShadowSecondary: "none",
      boxShadowTertiary: "none",
      controlOutlineWidth: 1,
      controlOutline: isDark ? "rgba(244, 244, 245, 0.16)" : "rgba(17, 17, 17, 0.14)",
      fontSize: 14,
      fontFamily: '"PT Serif", "Songti SC", "STSong", "Noto Serif SC", "SimSun", serif',
      fontFamilyCode: '"JetBrains Mono", "SF Mono", ui-monospace, SFMono-Regular, Menlo, Consolas, monospace',
      motionDurationFast: "0.12s",
      motionDurationMid: "0.18s",
      motionDurationSlow: "0.22s",
      motionEaseInOut: "cubic-bezier(0.22, 1, 0.36, 1)",
      motionEaseOut: "cubic-bezier(0.22, 1, 0.36, 1)"
    },
    components: {
      Button: {
        primaryShadow: "none",
        defaultShadow: "none",
        dangerShadow: "none",
        primaryColor: isDark ? "#111111" : "#ffffff",
        borderRadius: 2,
        borderRadiusSM: 2
      },
      Card: {
        borderRadiusLG: 2,
        paddingLG: 14,
        paddingSM: 10,
        headerHeight: 40,
        headerHeightSM: 36,
        headerFontSize: 14,
        headerFontSizeSM: 13
      },
      Menu: {
        itemBorderRadius: 2,
        itemHeight: 36,
        itemMarginBlock: 2,
        itemMarginInline: 0,
        itemPaddingInline: 12,
        itemSelectedBg: isDark ? "#222227" : "#f4f4f5",
        itemSelectedColor: isDark ? "#f4f4f5" : "#111111",
        itemHoverBg: isDark ? "#1a1a1f" : "#fafafa",
        activeBarBorderWidth: 0
      },
      Table: {
        borderRadius: 0,
        headerBorderRadius: 0,
        headerBg: isDark ? "#18181c" : "#fafafa",
        headerColor: isDark ? "#a1a1aa" : "#52525b",
        cellPaddingBlock: 9,
        cellPaddingInline: 12,
        cellPaddingBlockSM: 6,
        cellPaddingInlineSM: 10,
        rowHoverBg: isDark ? "#1d1d22" : "#fafafa"
      },
      Tabs: {
        inkBarColor: isDark ? "#f4f4f5" : "#111111",
        itemActiveColor: isDark ? "#f4f4f5" : "#111111",
        itemSelectedColor: isDark ? "#f4f4f5" : "#111111",
        itemHoverColor: isDark ? "#f4f4f5" : "#111111",
        horizontalMargin: "0 0 12px 0"
      },
      Tag: { borderRadiusSM: 2 },
      Modal: { borderRadiusLG: 2 },
      Input: { borderRadius: 2, activeShadow: "none" },
      InputNumber: { borderRadius: 2, activeShadow: "none" },
      Select: { borderRadius: 2 },
      Alert: { borderRadiusLG: 2 }
    }
  };
}

export function ThemeProvider({ children }) {
  const [mode, setModeState] = useState(readInitialMode);

  useEffect(() => {
    document.documentElement.setAttribute("data-theme", mode);
    document.documentElement.style.colorScheme = mode;
    try {
      window.localStorage.setItem(STORAGE_KEY, mode);
    } catch {
      // 忽略写入异常。
    }
  }, [mode]);

  const setMode = useCallback((next) => {
    if (next === "dark" || next === "light") {
      setModeState(next);
    }
  }, []);

  const toggleTheme = useCallback(() => {
    setModeState((current) => (current === "dark" ? "light" : "dark"));
  }, []);

  const contextValue = useMemo(
    () => ({ mode, isDark: mode === "dark", toggleTheme, setMode }),
    [mode, toggleTheme, setMode]
  );

  const antdTheme = useMemo(() => buildAntdTheme(mode), [mode]);

  return (
    <ThemeModeContext.Provider value={contextValue}>
      <ConfigProvider theme={antdTheme}>{children}</ConfigProvider>
    </ThemeModeContext.Provider>
  );
}

export function useThemeMode() {
  return useContext(ThemeModeContext);
}
