const toneMap = {
  green: "ok",
  orange: "warn",
  red: "danger",
  blue: "info",
  gold: "warn"
};

// StatusTag：极简扁平状态标识，圆点 + 纯文字取代厚重色块标签。
function StatusTag({ status, metaMap }) {
  const meta = metaMap[status];
  const label = meta ? meta.label : status;
  const tone = meta ? toneMap[meta.color] || "neutral" : "neutral";
  return (
    <span className={`status-badge status-badge--${tone}`}>
      <span className="status-badge__dot" aria-hidden="true" />
      {label}
    </span>
  );
}

export default StatusTag;
