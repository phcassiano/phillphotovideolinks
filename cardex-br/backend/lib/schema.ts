import { z } from "zod";

/** Saída estruturada que pedimos ao Claude. Convertida depois para o contrato do app. */
export const VehicleAnalysisSchema = z.object({
  is_vehicle: z.boolean().describe("true se há um automóvel/picape/van reconhecível como assunto principal da foto"),
  vehicle_count: z.number().int().describe("quantos veículos aparecem em destaque (inteiros e próximos)"),
  make: z.string().nullable().describe("marca, ex.: Volkswagen"),
  model: z.string().nullable().describe("modelo sem a marca, ex.: Golf GTI"),
  generation: z.string().nullable().describe("geração/código, ex.: MK7, G5, 2ª geração"),
  year_start: z.number().int().nullable(),
  year_end: z.number().int().nullable(),
  category: z.string().nullable().describe("categoria em português, ex.: Hatch compacto, SUV médio, Sedã premium"),
  body_type: z.enum(["Hatch", "Sedã", "SUV", "Picape", "Esportivo", "Clássico", "Utilitário", "Perua", "Minivan", "Outro"]).nullable(),
  color: z.enum(["Branco", "Prata", "Preto", "Cinza", "Vermelho", "Azul", "Verde", "Amarelo", "Bege", "Laranja", "Marrom", "Vinho", "Dourado", "Outra"]).nullable(),
  confidence: z.number().describe("0 a 1: confiança em marca+modelo"),
  rarity: z.enum(["COMUM", "INCOMUM", "RARO", "EPICO", "LENDARIO"]),
  value_min_brl: z.number().int().nullable(),
  value_max_brl: z.number().int().nullable(),
  seats: z.number().int().nullable(),
  doors: z.number().int().nullable(),
  fuel: z.string().nullable(),
  transmission: z.string().nullable(),
  engine: z.string().nullable(),
  alternatives: z
    .array(z.object({ make: z.string(), model: z.string(), confidence: z.number() }))
    .describe("até 3 outras possibilidades, mais prováveis primeiro"),
});

export type VehicleAnalysis = z.infer<typeof VehicleAnalysisSchema>;

/** Resposta no formato de docs/backend-contract.md. */
export interface RecognizeResponse {
  scan_id: string;
  is_vehicle: boolean;
  vehicle_count: number;
  make: string | null;
  model: string | null;
  generation: string | null;
  year_range: { start: number; end: number } | null;
  category: string | null;
  body_type: string | null;
  color: string | null;
  confidence: number;
  rarity: string;
  estimated_value_brl: {
    min: number;
    max: number;
    currency: "BRL";
    source_label: string;
    disclaimer: string;
  } | null;
  specs: { seats: number | null; doors: number | null; fuel: string | null; transmission: string | null; engine: string | null };
  alternatives: { make: string; model: string; confidence: number }[];
}

const clamp01 = (n: number) => Math.min(1, Math.max(0, Number.isFinite(n) ? n : 0));
const currentYear = () => new Date().getUTCFullYear();
const validYear = (y: number | null) => (y != null && y >= 1900 && y <= currentYear() + 1 ? y : null);

export function toContract(a: VehicleAnalysis, scanId: string): RecognizeResponse {
  const start = validYear(a.year_start);
  const end = validYear(a.year_end);
  const years = start ?? end;
  const yearsEnd = end ?? start;
  const hasValue =
    a.value_min_brl != null && a.value_max_brl != null && a.value_min_brl > 0 && a.value_max_brl > 0;
  const isVehicle = a.is_vehicle && !!a.make?.trim() && !!a.model?.trim();
  return {
    scan_id: scanId,
    is_vehicle: isVehicle,
    vehicle_count: Math.max(isVehicle ? 1 : 0, a.vehicle_count),
    make: a.make?.trim() || null,
    model: a.model?.trim() || null,
    generation: a.generation?.trim() || null,
    year_range: years != null && yearsEnd != null ? { start: Math.min(years, yearsEnd), end: Math.max(years, yearsEnd) } : null,
    category: a.category?.trim() || a.body_type || null,
    body_type: a.body_type,
    color: a.color,
    confidence: clamp01(a.confidence),
    rarity: a.rarity,
    estimated_value_brl: hasValue
      ? {
          min: Math.min(a.value_min_brl!, a.value_max_brl!),
          max: Math.max(a.value_min_brl!, a.value_max_brl!),
          currency: "BRL",
          source_label: "Estimativa por IA",
          disclaimer: "Valor estimado. Não é avaliação oficial.",
        }
      : null,
    specs: { seats: a.seats, doors: a.doors, fuel: a.fuel, transmission: a.transmission, engine: a.engine },
    alternatives: a.alternatives
      .filter((x) => x.make.trim() && x.model.trim())
      .slice(0, 3)
      .map((x) => ({ make: x.make.trim(), model: x.model.trim(), confidence: clamp01(x.confidence) })),
  };
}
