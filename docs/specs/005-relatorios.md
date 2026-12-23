# 005: Relatórios

## Objetivo
Dar ao ADMIN contagens de consultas por período, em JSON.

## Regras
- O período filtra pelo início da consulta, não pela data do pedido.
- `de` e `ate` são obrigatórios, e `de` deve ser anterior a `ate`; senão, 400.
- Por status: AGENDADA, REJEITADA e CANCELADA sempre aparecem, com zero se não houver.
- Por médico: conta só AGENDADA. Médico sem consulta no período não aparece. Médico excluído aparece.
- A especialidade é a atual do médico, não a da época da consulta.
- Leitura do schema `consultas` com usuário só de `SELECT`.

## Contrato

| Endpoint | Acesso |
|---|---|
| `GET /relatorios/consultas-por-status?de=&ate=` | ADMIN |
| `GET /relatorios/consultas-por-medico?de=&ate=` | ADMIN |

```jsonc
// consultas-por-status
{"de": "...", "ate": "...", "totais": {"AGENDADA": 12, "REJEITADA": 3, "CANCELADA": 2}}
// consultas-por-medico, do maior total para o menor, depois por nome
{"de": "...", "ate": "...", "medicos": [
  {"medicoId": "<uuid>", "nome": "Ana Souza", "especialidade": "Cardiologia", "total": 7}
]}
```

### Cache Redis
- Chave: tipo + `de` + `ate`, convertidos para UTC. TTL de 60s por env (`RELATORIO_CACHE_TTL`).
- Só expira por TTL: o relatório pode estar até 60s atrasado.
- O papel ADMIN é checado antes de ler o cache.

## Notas para o e2e
Cada teste usa um período futuro único e só pede o relatório depois que suas consultas foram processadas.

## Ponto a confirmar
"Por médico" conta só AGENDADA. A alternativa é detalhar os três status por médico.

## Cenários
Aguardando o usuário.
