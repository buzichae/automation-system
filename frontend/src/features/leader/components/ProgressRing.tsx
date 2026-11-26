const SIZE = 160;
const STROKE = 16;
const RADIUS = (SIZE - STROKE) / 2;
const CIRCUMFERENCE = 2 * Math.PI * RADIUS;

type ProgressRingProps = {
  /** 0~100 */
  value: number;
  label: string;
};

/**
 * 과정별 진행률 원 (시안: 160px 원, 연한 바탕 + 주황 채움, 가운데 퍼센트).
 * 시안의 원은 자리표시라 채움 정도를 고리(stroke)로 그렸다.
 */
export function ProgressRing({ value, label }: ProgressRingProps) {
  const percent = Math.min(100, Math.max(0, Math.round(value)));
  return (
    <div className="flex w-40 shrink-0 flex-col items-center gap-2">
      <div className="relative size-40">
        <svg viewBox={`0 0 ${SIZE} ${SIZE}`} className="size-40 -rotate-90" role="img" aria-label={`${label} 진행률 ${percent}%`}>
          <circle cx={SIZE / 2} cy={SIZE / 2} r={RADIUS} fill="none" strokeWidth={STROKE} className="stroke-slate-50 dark:stroke-greyscale-50" />
          <circle
            cx={SIZE / 2}
            cy={SIZE / 2}
            r={RADIUS}
            fill="none"
            strokeWidth={STROKE}
            strokeLinecap="round"
            strokeDasharray={CIRCUMFERENCE}
            strokeDashoffset={CIRCUMFERENCE * (1 - percent / 100)}
            className="stroke-orange-600"
          />
        </svg>
        <span aria-hidden="true" className="absolute inset-0 flex items-center justify-center text-lg font-bold leading-7 text-black dark:text-greyscale-50">
          {percent}%
        </span>
      </div>
      <span className="text-center text-lg font-bold leading-7 text-black dark:text-greyscale-50">{label}</span>
    </div>
  );
}
