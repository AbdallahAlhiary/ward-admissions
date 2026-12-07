import { describe, expect, it } from "vitest";
import { fetchServiceStatus } from "./serviceStatus";

const respond = (status: number) => async () => new Response(null, { status });

describe("fetchServiceStatus", () => {
  it("reports up when the readiness probe answers 200", async () => {
    expect(await fetchServiceStatus(respond(200))).toBe("up");
  });

  it.each([502, 503, 504])("treats %i from the hosting proxy as a starting server", async (code) => {
    expect(await fetchServiceStatus(respond(code))).toBe("starting");
  });

  it("reports unavailable for other errors and network failures", async () => {
    expect(await fetchServiceStatus(respond(500))).toBe("unavailable");
    expect(
      await fetchServiceStatus(async () => {
        throw new TypeError("network down");
      }),
    ).toBe("unavailable");
  });
});
