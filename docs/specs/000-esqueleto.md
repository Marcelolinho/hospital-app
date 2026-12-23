# 000: Esqueleto

## Objetivo
Provar o caminho e2e → Keycloak → gateway → MS Consultas → Postgres antes de qualquer regra de negócio.

## Regras
- O compose sobe Postgres, Keycloak, gateway e MS Consultas. `up --wait` só termina com todos saudáveis.
- Só o gateway e o Keycloak publicam portas, em `127.0.0.1`. O MS Consultas só é alcançável pelo gateway.
- O realm é importado na subida, com os três papéis e o usuário ADMIN.
- As senhas do realm e do compose são só para desenvolvimento.

## Contrato

| Endpoint | Acesso | Resposta |
|---|---|---|
| `GET /actuator/health` | público | 200 `{"status":"UP"}` (saúde do gateway) |
| `GET /me` | autenticado | 200 `{"sub":"<uuid>","papeis":["ADMIN"]}`, respondido pelo MS Consultas |

`GET /me` existe porque ainda não há endpoint de negócio. Ele prova o repasse do token e servirá ao front.

| Item | Valor |
|---|---|
| Gateway | `http://localhost:8080` |
| Keycloak | `http://localhost:8081` |
| Client de login | `hospital-app`, público, password grant |
| Client do harness | `e2e-admin`, confidencial, service account com `manage-users` e `view-realm` |

### Issuer do Keycloak
O e2e pega o token em `localhost:8081`, mas os serviços alcançam o Keycloak pela rede do compose. Por isso:
- issuer fixo: `http://localhost:8081/realms/hospital`
- JWKS: `http://keycloak:8080/realms/hospital/protocol/openid-connect/certs`

### Harness
- Cria o usuário com email, nome, sobrenome e senha não temporária; sem isso o Keycloak pode recusar o password grant.
- Atribui o papel e devolve `sub` e token.

## Cenários
Aguardando o usuário.
