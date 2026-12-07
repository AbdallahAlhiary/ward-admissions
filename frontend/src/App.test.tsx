import { render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { App } from "./App";

afterEach(() => vi.unstubAllGlobals());

it("shows the demo notice and the server status", async () => {
  vi.stubGlobal("fetch", vi.fn(async () => new Response(null, { status: 200 })));

  render(<App />);

  expect(screen.getByText(/fictional data/i)).toBeInTheDocument();
  expect(await screen.findByText("Server ready")).toBeInTheDocument();
});
