// The product's mark: three beds seen from above, two taken and one free. The same "bed strip" idea runs through
// the bed board and the capacity summaries.

export function BrandMark({ size = 22 }: { size?: number }) {
  return (
    <svg className="brand-mark" width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      <rect x="2.5" y="4" width="5" height="16" rx="1.4" fill="currentColor" />
      <rect x="9.5" y="4" width="5" height="16" rx="1.4" fill="currentColor" />
      <rect x="16.5" y="4" width="5" height="16" rx="1.4" className="brand-mark-free" />
      <rect x="3.6" y="5.2" width="2.8" height="2.6" rx="0.6" className="brand-mark-pillow" />
      <rect x="10.6" y="5.2" width="2.8" height="2.6" rx="0.6" className="brand-mark-pillow" />
    </svg>
  );
}

export function Wordmark() {
  return (
    <span className="wordmark">
      <BrandMark />
      <span>Ward Admissions</span>
    </span>
  );
}
