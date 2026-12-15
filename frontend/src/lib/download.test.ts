import { downloadText, fileBase } from "./download";

describe("fileBase", () => {
  it("makes a short, safe file name from a title", () => {
    expect(fileBase("Pending orders: before index", "analysis")).toBe("dblens-pending-orders-before-index");
    expect(fileBase("Hash Join · orders, customers · 13.0 ms", "analysis")).toBe("dblens-hash-join-orders-customers-13-0-ms");
    expect(fileBase("Café ünïcode", "x")).toBe("dblens-cafe-unicode");
    expect(fileBase("   ", "analysis")).toBe("dblens-analysis");
    expect(fileBase(undefined, "comparison")).toBe("dblens-comparison");
    expect(fileBase("a".repeat(100), "x")).toHaveLength("dblens-".length + 60);
  });
});

describe("downloadText", () => {
  it("downloads the text through a temporary link", () => {
    const create = vi.fn(() => "blob:test");
    const revoke = vi.fn();
    Object.assign(URL, { createObjectURL: create, revokeObjectURL: revoke });
    const click = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
    downloadText("report.md", "# hi", "text/markdown");
    expect(create).toHaveBeenCalledTimes(1);
    const blob = (create.mock.calls[0] as unknown as [Blob])[0];
    expect(blob.type).toBe("text/markdown;charset=utf-8");
    expect(click).toHaveBeenCalledTimes(1);
    expect(document.querySelector("a[download]")).toBeNull();
  });
});
