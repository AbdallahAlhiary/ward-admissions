// Occupancy as a ring with one segment per bed, wards side by side: the percentage in the middle is something you
// can count. Pointing at a ward in the list beside it picks out that ward's beds.
import type { ReactNode } from "react";
import type { BedState } from "../features/shared";

export interface RingWard {
  id: string;
  name: string;
  beds: BedState[];
}

const SIZE = 240;
const R = 100;
const STROKE = 20;

function arc(from: number, to: number): string {
  const point = (a: number) => `${(SIZE / 2 + R * Math.sin(a)).toFixed(2)},${(SIZE / 2 - R * Math.cos(a)).toFixed(2)}`;
  return `M${point(from)}A${R},${R} 0 ${to - from > Math.PI ? 1 : 0} 1 ${point(to)}`;
}

export function BedRing({ wards, highlight, children, label }: { wards: RingWard[]; highlight: string | null; children: ReactNode; label: string }) {
  const total = wards.reduce((s, w) => s + w.beds.length, 0);
  const wardGap = wards.length > 1 ? 0.14 : 0;
  const per = total ? (2 * Math.PI - wardGap * wards.length) / total : 0;
  const pad = Math.min(0.03, per * 0.16);
  let angle = wardGap / 2;
  let index = 0;
  return (
    <div className="ring">
      <svg viewBox={`0 0 ${SIZE} ${SIZE}`} role="img" aria-label={label}>
        {wards.map((w) => {
          const start = angle;
          angle += per * w.beds.length + wardGap;
          return (
            <g key={w.id} className="ring-ward" data-dim={(highlight !== null && highlight !== w.id) || undefined}>
              {w.beds.map((state, i) => (
                <path
                  key={i}
                  d={arc(start + per * i + pad, start + per * (i + 1) - pad)}
                  data-state={state}
                  strokeWidth={STROKE}
                  style={{ animationDelay: `${index++ * 22}ms` }}
                />
              ))}
            </g>
          );
        })}
      </svg>
      <div className="ring-centre">{children}</div>
    </div>
  );
}
