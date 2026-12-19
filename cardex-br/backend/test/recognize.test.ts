import { describe, expect, it } from "vitest";
import { AnalysisError, handleRecognize, type Analyzer } from "../lib/recognize.js";
import { toContract, type VehicleAnalysis } from "../lib/schema.js";

const golf: VehicleAnalysis = {
  is_vehicle: true, vehicle_count: 1, make: "Volkswagen", model: "Golf GTI", generation: "MK7",
  year_start: 2019, year_end: 2014, category: "Hatch esportivo", body_type: "Hatch", color: "Vermelho",
  confidence: 1.4, rarity: "RARO", value_min_brl: 160000, value_max_brl: 130000,
  seats: 5, doors: 4, fuel: "Gasolina", transmission: "Automático", engine: "2.0 TSI",
  alternatives: [{ make: "Volkswagen", model: "Golf", confidence: 0.2 }, { make: " ", model: "x", confidence: 0.1 }],
};

const jpeg = (): Uint8Array<ArrayBuffer> => new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 4]);

function request(opts: { image?: Uint8Array<ArrayBuffer> | null; type?: string; headers?: Record<string, string>; id?: string } = {}) {
  const form = new FormData();
  if (opts.image !== null) form.append("image", new Blob([opts.image ?? jpeg()], { type: opts.type ?? "image/jpeg" }), "scan.jpg");
  form.append("locale", "pt-BR");
  form.append("country", "BR");
  form.append("client_scan_id", opts.id ?? "123e4567-e89b-12d3-a456-426614174000");
  return new Request("https://x/v1/vehicles/recognize", { method: "POST", body: form, headers: opts.headers });
}

const ok: Analyzer = async () => golf;

describe("toContract", () => {
  it("normaliza anos, valor, confiança e alternativas", () => {
    const r = toContract(golf, "id1");
    expect(r.year_range).toEqual({ start: 2014, end: 2019 });
    expect(r.estimated_value_brl).toMatchObject({ min: 130000, max: 160000, currency: "BRL" });
    expect(r.estimated_value_brl?.disclaimer).toContain("estimado");
    expect(r.confidence).toBe(1);
    expect(r.alternatives).toHaveLength(1);
  });

  it("sem marca ou modelo não conta como veículo; sem valor fica nulo", () => {
    const r = toContract({ ...golf, make: null, value_min_brl: null }, "id");
    expect(r.is_vehicle).toBe(false);
    expect(r.estimated_value_brl).toBeNull();
  });

  it("descarta anos absurdos", () => {
    expect(toContract({ ...golf, year_start: 1500, year_end: 3000 }, "id").year_range).toBeNull();
  });
});

describe("handleRecognize", () => {
  it("devolve o contrato com o scan_id do cliente", async () => {
    const res = await handleRecognize(request(), { analyzer: ok });
    expect(res.status).toBe(200);
    const body = await res.json();
    expect(body.scan_id).toBe("123e4567-e89b-12d3-a456-426614174000");
    expect(body.make).toBe("Volkswagen");
  });

  it("gera scan_id novo quando o do cliente é inválido", async () => {
    const body = await (await handleRecognize(request({ id: "<script>" }), { analyzer: ok })).json();
    expect(body.scan_id).toMatch(/^[0-9a-f-]{36}$/);
  });

  it("exige imagem JPEG", async () => {
    expect((await handleRecognize(request({ image: null }), { analyzer: ok })).status).toBe(400);
    const png = new Uint8Array([0x89, 0x50, 0x4e, 0x47]);
    expect((await handleRecognize(request({ image: png }), { analyzer: ok })).status).toBe(415);
  });

  it("recusa imagem grande demais", async () => {
    const big = new Uint8Array(5 * 1024 * 1024);
    big.set([0xff, 0xd8, 0xff]);
    expect((await handleRecognize(request({ image: big }), { analyzer: ok })).status).toBe(413);
  });

  it("aplica o token do cliente quando configurado", async () => {
    const cfg = { analyzer: ok, clientToken: "abc" };
    expect((await handleRecognize(request(), cfg)).status).toBe(401);
    expect((await handleRecognize(request({ headers: { "x-cardex-client": "abc" } }), cfg)).status).toBe(200);
  });

  it("mapeia recusa e erro inesperado", async () => {
    const refused: Analyzer = async () => { throw new AnalysisError(422, "refused", "x"); };
    const res = await handleRecognize(request(), { analyzer: refused });
    expect(res.status).toBe(422);
    expect((await res.json()).error).toBe("refused");
    const boom: Analyzer = async () => { throw new Error("boom"); };
    expect((await handleRecognize(request(), { analyzer: boom })).status).toBe(500);
  });

  it("só aceita POST", async () => {
    expect((await handleRecognize(new Request("https://x/", { method: "GET" }), { analyzer: ok })).status).toBe(405);
  });
});
