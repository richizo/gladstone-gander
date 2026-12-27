import { describe, expect, test } from "bun:test";
import { entries } from "../src/rules.ts";
import { card, pix, uid } from "./fixtures.ts";

const months = (list: ReturnType<typeof entries>) => list.map((e) => `${e.month}/${e.year}`);

describe("fatura", () => {
  test("compra até o dia 30 vai para o mês seguinte", () => {
    expect(months(entries([card({ at: "2027-03-30T23:59" })]))).toEqual(["Abr/2027"]);
  });

  test("compra no dia 31 vai para dois meses depois", () => {
    expect(months(entries([card({ at: "2027-03-31T00:00" })]))).toEqual(["Mai/2027"]);
  });

  test("dezembro de 2026 cai em janeiro de 2027 e é lançado", () => {
    expect(entries([card({ at: "2026-12-30T10:00" })])[0]).toMatchObject({ month: "Jan", year: 2027, launch: true });
  });

  test("fora de 2027 é registrado sem lançar", () => {
    const [entry] = entries([card({ at: "2027-12-15T10:00" })]);
    expect(entry).toMatchObject({ month: "Jan", year: 2028, launch: false });
    expect(entry?.reasons).toContain("fora de 2027: não lançar");
  });
});

describe("parcelas", () => {
  test("uma linha por mês e a sobra dos centavos na primeira", () => {
    const list = entries([card({ amountCents: 10000, installments: 3 })]);
    expect(months(list)).toEqual(["Abr/2027", "Mai/2027", "Jun/2027"]);
    expect(list.map((e) => e.amountCents)).toEqual([3334, 3333, 3333]);
    expect(list.map((e) => e.installment)).toEqual(["1/3", "2/3", "3/3"]);
  });
});

describe("Pix", () => {
  test("com saldo: cartão Saldo, mês do próprio Pix", () => {
    const [entry] = entries([pix({ at: "2027-03-31T10:00", counterparty: "Maria" })]);
    expect(entry).toMatchObject({ month: "Mar", card: "Saldo", description: "Maria", category: "Outros", review: true });
  });

  test("do Neon não tem destinatário", () => {
    const [entry] = entries([pix({ bank: "Neon", counterparty: "" })]);
    expect(entry).toMatchObject({ description: "Pix Neon", card: "Saldo" });
    expect(entry?.reasons).toContain("aviso sem destinatário");
  });

  const credit = () => card({ amountCents: 10340, counterparty: "PIX Sobrenome", at: "2027-03-10T15:00" });
  const sent = (over = {}) => pix({ amountCents: 10000, counterparty: "Nome", at: "2027-03-10T15:01", ...over });

  test("no crédito vira uma linha só, com o valor cobrado no cartão", () => {
    for (const list of [[credit(), sent()], [sent(), credit()]]) {
      const result = entries(list);
      expect(result).toHaveLength(1);
      expect(result[0]).toMatchObject({ amountCents: 10340, card: "Itaú", description: "PIX Sobrenome", month: "Abr" });
      expect(result[0]?.eventIds).toHaveLength(2);
    }
  });

  test.each([
    ["outro banco", { bank: "Pan" }],
    ["mais de 10 minutos", { at: "2027-03-10T15:11" }],
    ["diferença acima de 10%", { amountCents: 9000 }],
    ["Pix maior que a cobrança", { amountCents: 10341 }],
  ])("não junta: %s", (_, over) => {
    expect(entries([credit(), sent(over)])).toHaveLength(2);
  });

  test("cobrança de Pix sem par é sinalizada, e o Pix solto perto dela também", () => {
    const result = entries([credit(), sent({ at: "2027-03-10T15:11" })]);
    expect(result.find((e) => e.card === "Itaú")?.reasons).toContain("cobrança de Pix sem o aviso do Pix");
    expect(result.find((e) => e.card === "Saldo")?.reasons).toContain("pode ser o Pix de uma cobrança no cartão");
  });

  test("aviso do Pix repetido não passa sem marca", () => {
    const result = entries([credit(), sent(), sent({ at: "2027-03-10T15:02" })]);
    expect(result).toHaveLength(2);
    expect(result.find((e) => e.card === "Saldo")?.reasons).toContain("possível aviso repetido");
  });

  test("junta mesmo com espaço não separável no nome", () => {
    expect(entries([card({ amountCents: 10340, counterparty: "PIX\u00a0Sobrenome", at: "2027-03-10T15:00" }), sent()])).toHaveLength(1);
  });

  test("reconhece a cobrança mesmo que só reste PIX no nome", () => {
    expect(entries([card({ amountCents: 10340, counterparty: "PIX", at: "2027-03-10T15:00" }), sent()])).toHaveLength(1);
  });

  test("compra sem nome não é chamada de Pix", () => {
    expect(entries([card({ counterparty: "" })])[0]?.description).toBe("Compra Itaú");
  });

  test("compra comum não absorve um Pix", () => {
    expect(entries([card({ amountCents: 10340, at: "2027-03-10T15:00" }), sent()])).toHaveLength(2);
  });

  test("com dois candidatos usa o valor mais próximo e pede revisão", () => {
    const result = entries([credit(), sent({ id: uid(901), amountCents: 9500 }), sent({ id: uid(902) })]);
    expect(result).toHaveLength(2);
    const joined = result.find((e) => e.card === "Itaú");
    expect(joined?.eventIds).toContain(uid(902));
    expect(joined?.reasons).toContain("mais de um Pix possível");
  });
});

describe("registro ilegível", () => {
  const bad = (event: ReturnType<typeof card>) => ({ ...event, unreadable: true });
  const credit = () => card({ amountCents: 10340, counterparty: "PIX Sobrenome", at: "2027-03-10T15:00" });
  const sent = () => pix({ amountCents: 10000, at: "2027-03-10T15:01" });

  test.each([0, -1, 2_147_483_647])("com %i parcelas vira uma linha só", (installments) => {
    const list = entries([bad(card({ installments }))]);
    expect(list).toHaveLength(1);
    expect(list[0]).toMatchObject({ installment: "1/1", launch: false });
  });

  test.each([
    ["o Pix", [credit(), bad(sent())]],
    ["a cobrança", [bad(credit()), sent()]],
  ])("não é juntado quando %s está ilegível, e o vizinho é sinalizado", (_, events) => {
    const list = entries(events);
    expect(list).toHaveLength(2);
    expect(list.filter((e) => e.launch)[0]?.reasons).toContain("há registro ilegível por perto");
  });
});

describe("aviso repetido", () => {
  test("mesmo banco e valor em menos de 5 minutos: os dois ficam, o segundo para revisar", () => {
    const list = entries([card({ id: uid(903) }), card({ id: uid(904), at: "2027-03-10T10:04" })]);
    expect(list).toHaveLength(2);
    expect(list[0]?.reasons).not.toContain("possível aviso repetido");
    expect(list[1]?.reasons).toContain("possível aviso repetido");
  });
});
