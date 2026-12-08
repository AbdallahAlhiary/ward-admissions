import { useEffect, useState } from "react";
import type { PatientSummaryResponse } from "../../api/generated";
import { usePatientSearch } from "../../api/queries";
import { ageOn, formatDate } from "../../lib/format";
import { SearchInput } from "../../ui/components";
import { ErrorState } from "../../ui/QueryState";
import { SEX_LABEL } from "../shared";

export function useDebounced<T>(value: T, ms = 300): T {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setDebounced(value), ms);
    return () => clearTimeout(t);
  }, [value, ms]);
  return debounced;
}

/** Search by name or hospital number; the server returns at most 20 matches, demographics only. */
export function PatientSearch({
  initial = "",
  onQuery,
  children,
  autoFocus,
}: {
  initial?: string | undefined;
  onQuery?: (q: string) => void | undefined;
  autoFocus?: boolean | undefined;
  children: (results: PatientSummaryResponse[], q: string) => React.ReactNode;
}) {
  const [text, setText] = useState(initial);
  const q = useDebounced(text.trim());
  const search = usePatientSearch(q);
  useEffect(() => onQuery?.(q), [q, onQuery]);

  return (
    <div className="stack">
      <SearchInput
        label="Search patients"
        placeholder="Name or hospital number, e.g. Haddad or WA-0000012-3"
        value={text}
        autoFocus={autoFocus}
        onChange={(e) => setText(e.target.value)}
      />
      <div aria-live="polite">
        {q.length < 2 ? (
          <p className="subtle">Type at least two characters.</p>
        ) : search.isPending ? (
          <p className="subtle">Searching…</p>
        ) : search.isError ? (
          <ErrorState error={search.error} onRetry={() => void search.refetch()} compact />
        ) : (
          <>
            <p className="visually-hidden">
              {search.data.length} {search.data.length === 1 ? "match" : "matches"}
            </p>
            {children(search.data, q)}
          </>
        )}
      </div>
    </div>
  );
}

export function describePatient(p: PatientSummaryResponse): string {
  return `${formatDate(p.dateOfBirth)} (${ageOn(p.dateOfBirth)} y) · ${SEX_LABEL[p.sex] ?? p.sex}`;
}
