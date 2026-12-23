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
| Usuário ADMIN | `admin` / `admin` |
| Client de login | `hospital-app`, público, password grant |
| Client do harness | `e2e-admin` / `e2e-secret`, confidencial, service account com `manage-users` e `view-realm`; client scope `kc-admin-api`, exigido pela Admin API do Keycloak 26.8 |

### Issuer do Keycloak
O e2e pega o token em `localhost:8081`, mas os serviços alcançam o Keycloak pela rede do compose. Por isso:
- issuer fixo: `http://localhost:8081/realms/hospital`
- JWKS: `http://keycloak:8080/realms/hospital/protocol/openid-connect/certs`

### Harness
- Cria o usuário com email, nome, sobrenome e senha não temporária; sem isso o Keycloak pode recusar o password grant.
- Atribui o papel e devolve `sub` e token.

## Cenários
Cada cenário é um teste e2e; o identificador é a tag `@E2E-NNN-NN`. Um Esquema do Cenário é um teste parametrizado, com um caso por linha de Exemplos.

```gherkin
# language: pt
Funcionalidade: Esqueleto e2e, Keycloak, gateway e MS Consultas

  @E2E-000-01
  Cenário: Health check do gateway é público
    Quando uma requisição sem token chama GET /actuator/health no gateway
    Então a resposta é 200 com status "UP"

  @E2E-000-02
  Cenário: O ADMIN do seed se autentica e o token chega ao MS Consultas
    Dado o ADMIN do seed autenticado no client "hospital-app" por password grant
    Quando ele chama GET /me no gateway
    Então a resposta é 200
    E "papeis" é ["ADMIN"]
    E "sub" é igual ao sub do token

  @E2E-000-03
  Esquema do Cenário: Usuário criado pelo harness faz login e recebe o papel atribuído
    Dado um usuário novo criado pela Admin API do Keycloak com o papel <papel>
    Quando ele faz login no client "hospital-app" e chama GET /me
    Então a resposta é 200
    E "papeis" é ["<papel>"]
    E "sub" é o sub devolvido pelo harness

    Exemplos:
      | papel    |
      | PACIENTE |
      | MEDICO   |

  @E2E-000-04
  Esquema do Cenário: /me exige token válido
    Quando uma requisição chama GET /me com <credencial>
    Então a resposta é 401

    Exemplos:
      | credencial                                           |
      | nenhum cabeçalho Authorization                       |
      | "Authorization: Bearer lixo"                         |
      | um token válido com a assinatura adulterada          |
```
