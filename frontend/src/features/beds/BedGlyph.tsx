import type { BedState } from "../shared";

/** A bed from above: made up when free, somebody in it when taken, out of use when crossed. */
export function BedGlyph({ state }: { state: BedState }) {
  const taken = state === "occupied" || state === "leaving";
  return (
    <svg className="bed-glyph" data-state={state} viewBox="0 0 40 60" aria-hidden="true" focusable="false">
      <rect className="frame" x={1} y={1} width={38} height={58} rx={6} />
      <rect className="pillow" x={8} y={6} width={24} height={13} rx={4} />
      <rect className="blanket" x={4.5} y={taken ? 24 : 42} width={31} height={taken ? 31 : 13} rx={4} />
      {taken && <circle className="head" cx={20} cy={14} r={6.5} />}
      {state === "oos" && <path className="cross" d="M8,26 32,52M32,26 8,52" />}
    </svg>
  );
}
