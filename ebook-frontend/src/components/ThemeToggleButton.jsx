import { Tooltip } from "antd";
import { useThemeMode } from "../theme/ThemeProvider";

/** 纯图形主题切换按钮（浅色显示新月图标，深色显示太阳图标）。 */
export default function ThemeToggleButton({ className = "" }) {
  const { isDark, toggleTheme } = useThemeMode();
  const label = isDark ? "切换为浅色模式" : "切换为深色模式";

  return (
    <Tooltip title={label} placement="bottom">
      <button
        type="button"
        className={`theme-icon-btn${className ? ` ${className}` : ""}`}
        aria-label={label}
        onClick={toggleTheme}
      >
        {isDark ? (
          <svg
            width="16"
            height="16"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.75"
            strokeLinecap="round"
            strokeLinejoin="round"
            aria-hidden="true"
          >
            <circle cx="12" cy="12" r="4" />
            <path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M4.93 19.07l1.41-1.41M17.66 6.34l1.41-1.41" />
          </svg>
        ) : (
          <svg
            width="16"
            height="16"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.75"
            strokeLinecap="round"
            strokeLinejoin="round"
            aria-hidden="true"
          >
            <path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z" />
          </svg>
        )}
      </button>
    </Tooltip>
  );
}
