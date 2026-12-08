// A write the user starts: runs once, invalidates what it changed, and keeps the same Idempotency-Key while the
// user retries the same request, so a retry after a timeout cannot apply the change twice. A changed request gets
// a new key (the server refuses a reused key with a different body).
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useRef } from "react";
import { newIdempotencyKey } from "./http";
import { invalidate } from "./queries";

export function useAction<TInput, TResult>({
  run,
  invalidates = [],
  onSuccess,
}: {
  run: (input: TInput, idempotencyKey: string) => Promise<TResult>;
  invalidates?: readonly (readonly string[])[];
  onSuccess?: (result: TResult, input: TInput) => void;
}) {
  const client = useQueryClient();
  const last = useRef<{ body: string; key: string } | null>(null);

  const mutation = useMutation<TResult, Error, TInput>({
    mutationFn: (input) => {
      // Actions without input (retire, return to service) stringify to undefined: compare as "".
      const body = JSON.stringify(input) ?? "";
      if (last.current === null || last.current.body !== body) last.current = { body, key: newIdempotencyKey() };
      return run(input, last.current.key);
    },
    onSuccess: async (result, input) => {
      last.current = null;
      onSuccess?.(result, input);
      await invalidate(client, invalidates);
    },
  });

  return {
    submit: mutation.mutate,
    submitAsync: mutation.mutateAsync,
    busy: mutation.isPending,
    error: mutation.error,
    reset: () => {
      mutation.reset();
    },
  };
}
