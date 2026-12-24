#!/usr/bin/env bash
# Aceitação da fatia 6 (logs e auditoria no Cassandra, painéis no Grafana).
# 1:1 com os cenários @SMOKE-006-NN de docs/specs/006-logs-auditoria.md.
# Saída: "ok @SMOKE-006-NN ..." ou "FALHOU @SMOKE-006-NN ..." por cenário; exit != 0 se algum falhar.
# Requer: docker compose, curl, jq. O Cassandra é sempre religado ao sair.
export LC_ALL=C
set -u

RAIZ=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
COMPOSE=(docker compose -f "$RAIZ/infra/docker-compose.yml")
GATEWAY=${GATEWAY_URL:-http://localhost:8080}
KEYCLOAK=${KEYCLOAK_URL:-http://localhost:8081}
GRAFANA=${GRAFANA_URL:-http://127.0.0.1:3000}
GRAFANA_SENHA=${GRAFANA_PASSWORD:-admin}
SERVICOS_APP=(gateway consultas lembretes relatorios)

# ---------------------------------------------------------------- resultado
declare -A FALHAS
declare -A DESCR=(
  [01]="cada serviço grava logs em logs_aplicacao"
  [02]="auditoria de especialidade"
  [03]="auditoria de médico"
  [04]="auditoria da criação do paciente"
  [05]="auditoria da edição do paciente (/me e ADMIN)"
  [06]="auditoria da exclusão do paciente (/me e ADMIN)"
  [07]="auditoria do agendamento (AGENDADA e REJEITADA)"
  [08]="auditoria do cancelamento (paciente e ADMIN)"
  [09]="operação recusada não gera auditoria"
  [10]="nenhum dado pessoal nas duas tabelas"
  [11]="TTL padrão e compactação das duas tabelas"
  [12]="Cassandra parado e pausado: API normal, health, gravação volta"
  [13]="serviço sobe com o Cassandra parado e passa a gravar"
  [14]="Grafana exige login"
  [15]="fonte de dados do Cassandra saudável"
  [16]="dashboards logs e auditoria existem"
  [17]="consultas dos painéis devolvem a linha do teste"
)
IDS=(01 02 03 04 05 06 07 08 09 10 11 12 13 14 15 16 17)

falha() { local id=$1; shift; FALHAS[$id]+="    - $*"$'\n'; }

# ---------------------------------------------------------------- religar ao sair
restaurar() {
  timeout 60 "${COMPOSE[@]}" unpause cassandra >/dev/null 2>&1
  timeout 120 "${COMPOSE[@]}" start cassandra >/dev/null 2>&1
}
trap restaurar EXIT
trap 'restaurar; exit 130' INT TERM

# ---------------------------------------------------------------- utilidades
tok() { tr -dc 'a-z' </dev/urandom | head -c 8; }
uuid() { cat /proc/sys/kernel/random/uuid; }

cpf() {
  local n=() i s r
  while :; do
    for i in {0..8}; do n[i]=$((RANDOM % 10)); done
    [[ $(printf '%s\n' "${n[@]:0:9}" | sort -u | wc -l) -gt 1 ]] && break
  done
  s=0; for i in {0..8}; do s=$((s + n[i] * (10 - i))); done; r=$((s % 11)); n[9]=$((r < 2 ? 0 : 11 - r))
  s=0; for i in {0..9}; do s=$((s + n[i] * (11 - i))); done; r=$((s % 11)); n[10]=$((r < 2 ? 0 : 11 - r))
  printf '%s' "${n[@]}"
}
telefone() { printf '+55%d9%04d%04d' $((11 + RANDOM % 89)) $((RANDOM % 10000)) $((RANDOM % 10000)); }
crm() {
  local ufs=(AC AL AP AM BA CE DF ES GO MA MT MS MG PA PB PR PE PI RJ RN RS RO RR SC SP SE TO)
  printf '%06d/%s' $(((RANDOM * 32768 + RANDOM) % 1000000)) "${ufs[RANDOM % ${#ufs[@]}]}"
}
# início em :00 ou :30, depois de agora + N horas, em São Paulo
slot() {
  local t=$(($(date +%s) + $1 * 3600))
  t=$(((t / 1800 + 1) * 1800))
  TZ=America/Sao_Paulo date -d "@$t" +%Y-%m-%dT%H:%M:%S%:z
}
ts_utc() { date -u -d "@$1" '+%Y-%m-%d %H:%M:%S+0000'; }

# http METODO CAMINHO TOKEN [CORPO] -> HTTP_STATUS HTTP_BODY HTTP_MS
http() {
  local m=$1 p=$2 t=$3 b=${4-} out last
  local args=(-sS --max-time 30 -X "$m" -H 'Content-Type: application/json' -w $'\n%{http_code} %{time_total}')
  [[ -n $t ]] && args+=(-H "Authorization: Bearer $t")
  [[ -n $b ]] && args+=(--data "$b")
  out=$(curl "${args[@]}" "$GATEWAY$p" 2>&1) || true
  last=${out##*$'\n'}
  HTTP_BODY=${out%$'\n'*}
  HTTP_STATUS=${last%% *}
  [[ $HTTP_STATUS =~ ^[0-9]{3}$ ]] || { HTTP_STATUS=000; HTTP_MS=0; return; }
  HTTP_MS=$(awk -v s="${last##* }" 'BEGIN{printf "%d", s*1000}')
}
# acao "ids" esperado METODO CAMINHO TOKEN [CORPO]: marca falha nos cenários se o status não for o esperado
acao() {
  local ids=$1 esperado=$2 id; shift 2
  http "$@"
  if [[ $HTTP_STATUS != "$esperado" ]]; then
    for id in $ids; do falha "$id" "$1 $2 deveria responder $esperado, mas respondeu $HTTP_STATUS: ${HTTP_BODY:0:200}"; done
    return 1
  fi
}

# ---------------------------------------------------------------- Keycloak
KC_TOKEN_URL="$KEYCLOAK/realms/hospital/protocol/openid-connect/token"
kc_admin() {
  curl -sS --max-time 20 -d grant_type=client_credentials -d client_id=e2e-admin -d client_secret=e2e-secret "$KC_TOKEN_URL" | jq -r '.access_token // empty'
}
login() {
  curl -sS --max-time 20 -d grant_type=password -d client_id=hospital-app \
    --data-urlencode "username=$1" --data-urlencode "password=$2" "$KC_TOKEN_URL" | jq -r '.access_token // empty'
}
# novo_usuario PAPEL -> USR_SUB USR_TOKEN (vazios se falhar)
novo_usuario() {
  local papel=$1 nome adm role loc
  USR_SUB=""; USR_TOKEN=""
  nome="smoke-${papel,,}-$(tok)"
  adm=$(kc_admin); [[ -n $adm ]] || return 1
  loc=$(curl -sS --max-time 20 -D - -o /dev/null -X POST -H "Authorization: Bearer $adm" -H 'Content-Type: application/json' \
    --data "$(jq -n --arg u "$nome" '{username:$u,email:($u+"@smoke.test"),firstName:"Smoke",lastName:"E2E",enabled:true,emailVerified:true,credentials:[{type:"password",value:"Senha-smoke-1",temporary:false}]}')" \
    "$KEYCLOAK/admin/realms/hospital/users" | tr -d '\r' | awk 'tolower($1)=="location:"{print $2}')
  [[ -n $loc ]] || return 1
  USR_SUB=${loc##*/}
  role=$(curl -sS --max-time 20 -H "Authorization: Bearer $adm" "$KEYCLOAK/admin/realms/hospital/roles/$papel")
  curl -sS --max-time 20 -o /dev/null -X POST -H "Authorization: Bearer $adm" -H 'Content-Type: application/json' \
    --data "[$role]" "$KEYCLOAK/admin/realms/hospital/users/$USR_SUB/role-mappings/realm"
  USR_TOKEN=$(login "$nome" "Senha-smoke-1")
  [[ -n $USR_TOKEN ]]
}
renova_admin() { ADMIN_TOKEN=$(login admin admin); }

# ---------------------------------------------------------------- Cassandra
tem_cassandra_no_compose() { "${COMPOSE[@]}" config --services 2>/dev/null | grep -qx cassandra; }
# SMOKE_CQL_CONTAINER aponta o cqlsh para um container avulso (testes do próprio script); o padrão é o do compose
if [[ -n ${SMOKE_CQL_CONTAINER-} ]]; then CQL=(docker exec -i "$SMOKE_CQL_CONTAINER" cqlsh); else CQL=("${COMPOSE[@]}" exec -T cassandra cqlsh); fi
CQL_TIMEOUT=${CQL_TIMEOUT:-40}
cql() { timeout "$CQL_TIMEOUT" "${CQL[@]}" -e "$1" 2>&1; }

# cql_json QUERY (um "SELECT JSON ...") -> CQL_JSON, um array JSON com todas as linhas.
# Devolve != 0 e preenche CQL_ERRO se o cqlsh falhar, estourar o tempo ou se alguma linha não puder ser lida:
# nunca devolve um resultado parcial como se fosse completo.
# O cqlsh imprime cada barra invertida do texto em dobro (\ vira \\); sem desfazer isso, aspas no texto quebram o JSON.
cql_json() {
  local saida rc esperado linhas lidas
  CQL_JSON='[]'; CQL_ERRO=""
  saida=$(timeout "$CQL_TIMEOUT" "${CQL[@]}" -e "$1" 2>&1); rc=$?
  if ((rc != 0)); then CQL_ERRO="cqlsh saiu com código $rc: $(head -c 300 <<<"$saida" | tr '\n' ' ')"; return 1; fi
  esperado=$(grep -oE '^\([0-9]+ rows?\)' <<<"$saida" | grep -oE '[0-9]+' | head -1)
  [[ -n $esperado ]] || { CQL_ERRO="a saída do cqlsh não tem '(N rows)': $(head -c 300 <<<"$saida" | tr '\n' ' ')"; return 1; }
  linhas=$(grep -E '^[[:space:]]*\{' <<<"$saida" | sed 's/\\\\/\\/g')
  CQL_JSON=$(jq -sc '.' <<<"$linhas" 2>&1) || { CQL_ERRO="linha ilegível na saída do cqlsh: $(head -c 300 <<<"$CQL_JSON")"; CQL_JSON='[]'; return 1; }
  lidas=$(jq length <<<"$CQL_JSON")
  ((lidas == esperado)) || { CQL_ERRO="o cqlsh anunciou $esperado linhas e li $lidas"; CQL_JSON='[]'; return 1; }
}
cassandra_pronto() { cql "SELECT now() FROM system.local;" | grep -q '[0-9a-f]\{8\}-'; }
esperar_cassandra() { # limite
  local fim=$((SECONDS + $1))
  while ((SECONDS < fim)); do cassandra_pronto && return 0; sleep 3; done
  return 1
}

# dump_aud -> AUD (array JSON com as linhas de auditoria desde T0); AUD_OK=0 e AUD_ERRO se a leitura falhar
dump_aud() {
  local m1 m2
  m1=$(date -u -d "@$T0" +%Y-%m); m2=$(date -u +%Y-%m)
  if cql_json "SELECT JSON ator_sub, ator_papel, acao, recurso_tipo, recurso_id, motivo, instante FROM hospital.auditoria WHERE mes IN ('$m1','$m2') AND instante >= '$T0TS';"; then
    AUD=$CQL_JSON; AUD_OK=1; AUD_ERRO=""
  else AUD='[]'; AUD_OK=0; AUD_ERRO=$CQL_ERRO; fi
}
# dump_logs -> LOGS (array JSON com os logs dos 4 serviços desde T0); LOGS_OK=0 e LOGS_ERRO se qualquer leitura falhar
dump_logs() {
  local s d1 d2 partes=()
  d1=$(date -u -d "@$T0" +%F); d2=$(date -u +%F)
  LOGS_OK=1; LOGS_ERRO=""
  for s in "${SERVICOS_APP[@]}"; do
    if cql_json "SELECT JSON servico, nivel, logger, mensagem, excecao, instante FROM hospital.logs_aplicacao WHERE servico='$s' AND dia IN ('$d1','$d2') AND instante >= '$T0TS';"; then
      partes+=("$CQL_JSON")
    else LOGS_OK=0; LOGS_ERRO+="$s: $CQL_ERRO; "; fi
  done
  LOGS=$(printf '%s\n' "${partes[@]}" | jq -sc 'add // []' 2>/dev/null)
  [[ -n $LOGS ]] || LOGS='[]'
}
esperar_aud() { # recurso_id limite
  local fim=$((SECONDS + $2))
  while ((SECONDS < fim)); do
    dump_aud
    ((AUD_OK)) && jq -e --arg r "$1" 'any(.[]; .recurso_id==$r)' <<<"$AUD" >/dev/null && return 0
    sleep 2
  done
  return 1
}
# aud_legivel ID: a última leitura da auditoria precisa ter sido completa
aud_legivel() { ((AUD_OK)) || { falha "$1" "a leitura da auditoria falhou: $AUD_ERRO"; return 1; }; }
aud_n() { jq --arg r "$1" --arg a "$2" '[.[]|select(.recurso_id==$r and .acao==$a)]|length' <<<"$AUD"; }
aud_do_recurso() { jq -r --arg r "$1" '[.[]|select(.recurso_id==$r)|.acao]|sort|join(",")' <<<"$AUD"; }
aud_do_ator() { jq --arg s "$1" '[.[]|select(.ator_sub==$s)]|length' <<<"$AUD"; }

# confere_aud ID RECURSO ACAO SUB PAPEL TIPO [MOTIVO]  (exatamente 1 linha, campos corretos)
confere_aud() {
  local sid=$1 rec=$2 acao=$3 sub=$4 papel=$5 tipo=$6 mot=${7-null} n linha par campo esp real
  [[ -n $rec ]] || { falha "$sid" "$acao: o recurso não foi criado (ver erros acima)"; return; }
  n=$(aud_n "$rec" "$acao")
  [[ $n == 1 ]] || { falha "$sid" "$acao do recurso $rec: esperava 1 linha, achei $n"; return; }
  linha=$(jq -c --arg r "$rec" --arg a "$acao" '[.[]|select(.recurso_id==$r and .acao==$a)][0]' <<<"$AUD")
  for par in "ator_sub=$sub" "ator_papel=$papel" "recurso_tipo=$tipo" "motivo=$mot"; do
    campo=${par%%=*}; esp=${par#*=}
    real=$(jq -r ".$campo // \"null\"" <<<"$linha")
    [[ $real == "$esp" ]] || falha "$sid" "$acao do recurso $rec: $campo esperado '$esp', veio '$real'"
  done
  [[ $(jq -r '.instante // "null"' <<<"$linha") != null ]] || falha "$sid" "$acao do recurso $rec: instante vazio"
}

# ---------------------------------------------------------------- cadastro de apoio
# cria_paciente IDS -> PAC_ID PAC_SUB PAC_TOKEN PAC_NOME PAC_CPF PAC_TEL
cria_paciente() {
  local ids=$1
  PAC_ID=""; PAC_NOME="Smoke Paciente $(tok)"; PAC_CPF=$(cpf); PAC_TEL=$(telefone)
  novo_usuario PACIENTE || { for i in $ids; do falha "$i" "não consegui criar o usuário PACIENTE no Keycloak"; done; return 1; }
  PAC_SUB=$USR_SUB; PAC_TOKEN=$USR_TOKEN
  acao "$ids" 201 POST /pacientes/me "$PAC_TOKEN" "$(jq -n --arg n "$PAC_NOME" --arg c "$PAC_CPF" --arg t "$PAC_TEL" '{nome:$n,cpf:$c,telefone:$t}')" || return 1
  PAC_ID=$(jq -r .id <<<"$HTTP_BODY")
  PII+=("$PAC_NOME" "${PAC_NOME##* }" "$PAC_CPF" "$PAC_TEL" "${PAC_TEL#+}")
}
cria_especialidade() { # ids -> ESP_ID ESP_NOME
  ESP_NOME="Smoke Esp $(tok)"; ESP_ID=""
  acao "$1" 201 POST /especialidades "$ADMIN_TOKEN" "$(jq -n --arg n "$ESP_NOME" '{nome:$n}')" || return 1
  ESP_ID=$(jq -r .id <<<"$HTTP_BODY")
}
cria_medico() { # ids especialidade_id -> MED_ID MED_NOME MED_CRM
  MED_NOME="Smoke Medico $(tok)"; MED_CRM=$(crm); MED_ID=""
  acao "$1" 201 POST /medicos "$ADMIN_TOKEN" "$(jq -n --arg n "$MED_NOME" --arg c "$MED_CRM" --arg e "$2" --arg k "$(uuid)" '{nome:$n,crm:$c,especialidadeId:$e,keycloakUserId:$k}')" || return 1
  MED_ID=$(jq -r .id <<<"$HTTP_BODY")
  PII+=("$MED_NOME" "${MED_NOME##* }" "$MED_CRM")
}
# agenda IDS TOKEN MEDICO_ID HORAS -> CONS_ID CONS_STATUS (espera o processamento, no máximo 30 s)
agenda() {
  local ids=$1 token=$2 medico=$3 horas=$4 fim
  CONS_ID=""; CONS_STATUS=""
  acao "$ids" 202 POST /consultas "$token" "$(jq -n --arg m "$medico" --arg i "$(slot "$horas")" '{medicoId:$m,inicio:$i}')" || return 1
  CONS_ID=$(jq -r .id <<<"$HTTP_BODY")
  fim=$((SECONDS + 30))
  while ((SECONDS < fim)); do
    http GET "/consultas/$CONS_ID" "$token"
    if [[ $HTTP_STATUS == 200 ]]; then CONS_STATUS=$(jq -r .status <<<"$HTTP_BODY"); CONS_MOTIVO=$(jq -r '.motivo // "null"' <<<"$HTTP_BODY"); return 0; fi
    sleep 1
  done
  for i in $ids; do falha "$i" "a consulta $CONS_ID não foi processada em 30 s (GET seguiu em $HTTP_STATUS)"; done
  return 1
}

sem_cassandra() { # ids...
  local id; for id in "$@"; do falha "$id" "Cassandra indisponível: $CASS_MSG"; done
}

# ================================================================ 01
s01() {
  local s linha d1 d2
  ((CASS_OK)) || { sem_cassandra 01; return; }
  d1=$(date -u -d '24 hours ago' +%F); d2=$(date -u +%F)
  for s in "${SERVICOS_APP[@]}"; do
    if ! cql_json "SELECT JSON servico, nivel, instante FROM hospital.logs_aplicacao WHERE servico='$s' AND dia IN ('$d1','$d2') AND instante >= '$(ts_utc $(($(date +%s) - 86400)))' LIMIT 1;"; then
      falha 01 "$s: a leitura de logs_aplicacao falhou: $CQL_ERRO"; continue
    fi
    linha=$(jq -c '.[0] // empty' <<<"$CQL_JSON")
    [[ -n $linha ]] || { falha 01 "$s: nenhuma linha em logs_aplicacao nas últimas 24 h"; continue; }
    jq -e '.nivel|IN("INFO","WARN","ERROR")' <<<"$linha" >/dev/null || falha 01 "$s: nível inesperado em $linha"
    jq -e '.instante != null' <<<"$linha" >/dev/null || falha 01 "$s: instante vazio em $linha"
  done
  dump_logs
  if ((LOGS_OK)); then
    jq -e 'any(.[]; .nivel=="DEBUG" or .nivel=="TRACE")' <<<"$LOGS" >/dev/null && falha 01 "há linhas de log DEBUG/TRACE desde o início da execução"
  else falha 01 "a leitura dos logs falhou, então a ausência de DEBUG/TRACE não está provada: $LOGS_ERRO"; fi
}
# ================================================================ 02 a 08
s02() {
  ((CASS_OK)) || { sem_cassandra 02; return; }
  aud_legivel 02 || return
  for a in ESPECIALIDADE_CRIADA ESPECIALIDADE_EDITADA ESPECIALIDADE_EXCLUIDA; do confere_aud 02 "$ESP1_ID" $a "$ADMIN_SUB" ADMIN ESPECIALIDADE; done
}
s03() {
  ((CASS_OK)) || { sem_cassandra 03; return; }
  aud_legivel 03 || return
  for a in MEDICO_CRIADO MEDICO_EDITADO MEDICO_EXCLUIDO; do confere_aud 03 "$MED1_ID" $a "$ADMIN_SUB" ADMIN MEDICO; done
}
s04() { ((CASS_OK)) || { sem_cassandra 04; return; }
  aud_legivel 04 || return; confere_aud 04 "$PA_ID" PACIENTE_CRIADO "$PA_SUB" PACIENTE PACIENTE; }
s05() {
  ((CASS_OK)) || { sem_cassandra 05; return; }
  aud_legivel 05 || return
  confere_aud 05 "$PA_ID" PACIENTE_EDITADO "$PA_SUB" PACIENTE PACIENTE
  confere_aud 05 "$PB_ID" PACIENTE_EDITADO "$ADMIN_SUB" ADMIN PACIENTE
}
s06() {
  ((CASS_OK)) || { sem_cassandra 06; return; }
  aud_legivel 06 || return
  confere_aud 06 "$PA_ID" PACIENTE_EXCLUIDO "$PA_SUB" PACIENTE PACIENTE
  confere_aud 06 "$PB_ID" PACIENTE_EXCLUIDO "$ADMIN_SUB" ADMIN PACIENTE
}
s07() {
  ((CASS_OK)) || { sem_cassandra 07; return; }
  aud_legivel 07 || return
  confere_aud 07 "$C1" CONSULTA_AGENDADA "${PC_SUB-}" PACIENTE CONSULTA null
  confere_aud 07 "$C2" CONSULTA_REJEITADA "${PC_SUB-}" PACIENTE CONSULTA MEDICO_NAO_ENCONTRADO
}
s08() {
  ((CASS_OK)) || { sem_cassandra 08; return; }
  aud_legivel 08 || return
  confere_aud 08 "$C3" CONSULTA_CANCELADA "${PC_SUB-}" PACIENTE CONSULTA
  confere_aud 08 "$C4" CONSULTA_CANCELADA "$ADMIN_SUB" ADMIN CONSULTA
  for c in "$C3" "$C4"; do [[ -z $c ]] || [[ $(aud_n "$c" CONSULTA_AGENDADA) == 1 ]] || falha 08 "a consulta $c deveria ter um só CONSULTA_AGENDADA"; done
}
s09() {
  local n
  ((CASS_OK)) || { sem_cassandra 09; return; }
  aud_legivel 09 || return
  ((SENT_PERDIDO == 0)) && [[ -n $SENT_ID ]] || { falha 09 "o registro sentinela não chegou em 90 s: a ausência não pode ser provada"; return; }
  [[ -n $PD_SUB ]] && { n=$(aud_do_ator "$PD_SUB"); [[ $n == 0 ]] || falha 09 "400: $n registros com o sub do paciente do pedido recusado"; }
  [[ -n $MD_SUB ]] && { n=$(aud_do_ator "$MD_SUB"); [[ $n == 0 ]] || falha 09 "403: $n registros com o sub do MEDICO negado"; }
  [[ -n $PE_SUB ]] && { n=$(aud_do_ator "$PE_SUB"); [[ $n == 0 ]] || falha 09 "404 (cancelar): $n registros com o sub do paciente"; }
  n=$(jq --arg r "$U404" '[.[]|select(.recurso_id==$r)]|length' <<<"$AUD"); [[ $n == 0 ]] || falha 09 "404 (PUT): $n registros do uuid inexistente"
  if [[ -n $ESP2_ID ]]; then n=$(aud_do_recurso "$ESP2_ID"); [[ $n == ESPECIALIDADE_CRIADA ]] || falha 09 "409 (nome repetido): a especialidade deveria ter só ESPECIALIDADE_CRIADA, tem '$n'"; fi
  [[ -n $PF_SUB ]] && { n=$(aud_do_ator "$PF_SUB"); [[ $n == 0 ]] || falha 09 "409 (CPF repetido): $n registros com o sub do segundo paciente"; }
  if [[ -n $C5 ]]; then n=$(aud_do_recurso "$C5"); [[ $n == CONSULTA_AGENDADA ]] || falha 09 "422: a consulta deveria ter só CONSULTA_AGENDADA, tem '$n'"; fi
}
s10() {
  local v achados="" i fim m
  ((CASS_OK)) || { sem_cassandra 10; return; }
  ((SENT_PERDIDO == 0)) || { falha 10 "o registro sentinela não chegou: a ausência não pode ser provada"; return; }
  fim=$((SECONDS + 30))
  while ((SECONDS < fim)); do dump_logs; ((LOGS_OK)) && [[ $(jq 'length' <<<"$LOGS") -gt 0 ]] && break; sleep 3; done
  ((LOGS_OK)) || { falha 10 "a leitura dos logs falhou: $LOGS_ERRO"; return; }
  aud_legivel 10 || return
  [[ $(jq 'length' <<<"$LOGS") -gt 0 ]] || { falha 10 "nenhuma linha de log desde o início da execução: sem logs, a ausência de dado pessoal não prova nada"; return; }
  PII+=("${PC_CPF-}")
  for v in "${PII[@]}"; do
    [[ -n $v ]] || continue
    for i in "$AUD" "$LOGS"; do
      if grep -qiF -- "$v" <<<"$i"; then achados+="'$v' "; fi
    done
    # CPF e telefone com máscara
    if [[ $v =~ ^[0-9]{11}$ ]]; then
      m="${v:0:3}.${v:3:3}.${v:6:3}-${v:9:2}"
      grep -qF -- "$m" <<<"$AUD$LOGS" && achados+="'$m' "
    fi
  done
  [[ -z $achados ]] || falha 10 "dado pessoal encontrado nas tabelas: $achados"
}
s11() {
  local out
  ((CASS_OK)) || { sem_cassandra 11; return; }
  cql_json "SELECT JSON table_name, default_time_to_live, compaction FROM system_schema.tables WHERE keyspace_name='hospital' AND table_name IN ('logs_aplicacao','auditoria');" || { falha 11 "a leitura de system_schema.tables falhou: $CQL_ERRO"; return; }
  out=$(jq -c '.[]' <<<"$CQL_JSON")
  [[ $(jq -r 'select(.table_name=="logs_aplicacao")|.default_time_to_live' <<<"$out") == 2592000 ]] || falha 11 "logs_aplicacao: default_time_to_live deveria ser 2592000"
  [[ $(jq -r 'select(.table_name=="auditoria")|.default_time_to_live' <<<"$out") == 31536000 ]] || falha 11 "auditoria: default_time_to_live deveria ser 31536000"
  for t in logs_aplicacao auditoria; do
    jq -e --arg t "$t" 'select(.table_name==$t)|.compaction.class|test("TimeWindowCompactionStrategy")' <<<"$out" >/dev/null || falha 11 "$t: deveria usar TimeWindowCompactionStrategy"
  done
}

# ================================================================ 12 e 13: Cassandra fora do ar
saudaveis() {
  local s st lista
  lista=$("${COMPOSE[@]}" ps --format '{{.Service}} {{.Health}}' 2>/dev/null)
  for s in "${SERVICOS_APP[@]}"; do
    st=$(awk -v s="$s" '$1==s{print $2}' <<<"$lista")
    [[ $st == healthy ]] || { echo "$s=${st:-ausente}"; return 1; }
  done
}
# até_aparecer_auditoria IDS LIMITE: faz POST /especialidades a cada 5 s até uma delas ser auditada
ate_gravar() {
  local id=$1 limite=$2 fim=$((SECONDS + $2)) ids=()
  while ((SECONDS < fim)); do
    renova_admin
    if cria_especialidade "$id"; then
      ids+=("$ESP_ID")
      dump_aud
      if ((AUD_OK)); then for e in "${ids[@]}"; do jq -e --arg r "$e" 'any(.[]; .recurso_id==$r)' <<<"$AUD" >/dev/null && return 0; done; fi
    fi
    sleep 5
  done
  return 1
}
inicio_consultas() { docker inspect -f '{{.State.StartedAt}}' "$("${COMPOSE[@]}" ps -q consultas)" 2>/dev/null; }

s12_caso() { # estado: parado|pausado
  local estado=$1 base=0 i max=0 inicio0 lat fim pc_ok
  renova_admin
  # medição com o Cassandra no ar
  for i in 1 2 3; do http GET /me "$ADMIN_TOKEN"; ((HTTP_MS > base)) && base=$HTTP_MS; http GET /especialidades "$ADMIN_TOKEN"; ((HTTP_MS > base)) && base=$HTTP_MS; done
  inicio0=$(inicio_consultas)
  if [[ $estado == parado ]]; then "${COMPOSE[@]}" stop cassandra >/dev/null 2>&1; else "${COMPOSE[@]}" pause cassandra >/dev/null 2>&1; fi
  fim=$((SECONDS + 30)); i=0
  while ((SECONDS < fim)); do
    ((i++))
    renova_admin
    http GET /me "$ADMIN_TOKEN"; [[ $HTTP_STATUS == 200 ]] || falha 12 "[$estado] GET /me respondeu $HTTP_STATUS"; ((HTTP_MS > max)) && max=$HTTP_MS
    http GET /especialidades "$ADMIN_TOKEN"; [[ $HTTP_STATUS == 200 ]] || falha 12 "[$estado] GET /especialidades respondeu $HTTP_STATUS"; ((HTTP_MS > max)) && max=$HTTP_MS
    http POST /especialidades "$ADMIN_TOKEN" "$(jq -n --arg n "Smoke Fora $(tok)" '{nome:$n}')"; [[ $HTTP_STATUS == 201 ]] || falha 12 "[$estado] POST /especialidades respondeu $HTTP_STATUS"; ((HTTP_MS > max)) && max=$HTTP_MS
    if ((i == 1)) && [[ -n $MED2_ID && -n ${PC_TOKEN-} ]]; then
      agenda 12 "$PC_TOKEN" "$MED2_ID" $((60 + RANDOM % 500)) || falha 12 "[$estado] o agendamento não foi processado"
      [[ ${CONS_STATUS:-} == AGENDADA ]] || falha 12 "[$estado] a consulta deveria ficar AGENDADA, ficou '${CONS_STATUS:-}'"
    fi
    sleep 2
  done
  ((max <= base + 1000)) || falha 12 "[$estado] resposta de ${max} ms; a mais lenta com o Cassandra no ar foi ${base} ms (limite: +1000 ms)"
  r=$(saudaveis) || falha 12 "[$estado] serviço fora de healthy: $r"
  if [[ $estado == parado ]]; then "${COMPOSE[@]}" start cassandra >/dev/null 2>&1; else "${COMPOSE[@]}" unpause cassandra >/dev/null 2>&1; fi
  esperar_cassandra 180 || { falha 12 "[$estado] o Cassandra não voltou a responder em 180 s"; return; }
  ate_gravar 12 120 || falha 12 "[$estado] a auditoria não voltou a ser gravada em 120 s depois do Cassandra voltar"
  [[ $(inicio_consultas) == "$inicio0" ]] || falha 12 "[$estado] o container consultas foi reiniciado"
}
s12() {
  ((CASS_OK)) || { sem_cassandra 12; return; }
  s12_caso parado
  s12_caso pausado
}
s13() {
  local fim
  ((CASS_OK)) || { sem_cassandra 13; return; }
  "${COMPOSE[@]}" stop cassandra >/dev/null 2>&1
  timeout 300 "${COMPOSE[@]}" up -d --force-recreate --no-deps consultas >/dev/null 2>&1 || falha 13 "não consegui recriar o container consultas"
  fim=$((SECONDS + 180))
  while ((SECONDS < fim)); do
    [[ $("${COMPOSE[@]}" ps --format '{{.Service}} {{.Health}}' | awk '$1=="consultas"{print $2}') == healthy ]] && break
    sleep 3
  done
  [[ $("${COMPOSE[@]}" ps --format '{{.Service}} {{.Health}}' | awk '$1=="consultas"{print $2}') == healthy ]] || falha 13 "consultas não ficou healthy em 180 s com o Cassandra parado"
  renova_admin
  http GET /especialidades "$ADMIN_TOKEN"; [[ $HTTP_STATUS == 200 ]] || falha 13 "com o Cassandra parado, GET /especialidades respondeu $HTTP_STATUS"
  "${COMPOSE[@]}" start cassandra >/dev/null 2>&1
  esperar_cassandra 180 || { falha 13 "o Cassandra não voltou a responder em 180 s"; return; }
  ate_gravar 13 120 || falha 13 "o consultas, que subiu com o Cassandra parado, não passou a gravar em 120 s"
}

# ================================================================ 14 a 17: Grafana
gget() { curl -sS --max-time 20 -w $'\n%{http_code}' "$@"; }
s14() {
  local c r
  ((GRAF_OK)) || { falha 14 "$GRAF_MSG"; return; }
  for c in /api/dashboards/uid/logs /api/datasources; do
    r=$(gget "$GRAFANA$c" | tail -1); [[ $r == 401 ]] || falha 14 "GET $c sem credenciais deveria dar 401, deu $r"
    r=$(gget -u "admin:$GRAFANA_SENHA" "$GRAFANA$c" | tail -1); [[ $r == 200 ]] || falha 14 "GET $c com admin deveria dar 200, deu $r"
  done
}
s15() {
  local uid saida
  ((GRAF_OK)) || { falha 15 "$GRAF_MSG"; return; }
  uid=$(curl -sS --max-time 20 -u "admin:$GRAFANA_SENHA" "$GRAFANA/api/datasources" | jq -r '[.[]|select(.type=="hadesarchitect-cassandra-datasource")][0].uid // empty')
  [[ -n $uid ]] || { falha 15 "nenhuma fonte de dados do tipo hadesarchitect-cassandra-datasource"; return; }
  saida=$(gget -u "admin:$GRAFANA_SENHA" "$GRAFANA/api/datasources/uid/$uid/health")
  [[ $(tail -1 <<<"$saida") == 200 ]] || falha 15 "health da fonte $uid respondeu $(tail -1 <<<"$saida"): $(head -n -1 <<<"$saida" | head -c 200)"
  [[ $(head -n -1 <<<"$saida" | jq -r .status 2>/dev/null) == OK ]] || falha 15 "health da fonte $uid sem status OK: $(head -n -1 <<<"$saida" | head -c 200)"
}
s16() {
  local uid titulo intervalo painel saida corpo
  ((GRAF_OK)) || { falha 16 "$GRAF_MSG"; return; }
  for par in "logs|Logs dos serviços|now-6h" "auditoria|Auditoria|now-24h"; do
    IFS='|' read -r uid titulo intervalo <<<"$par"
    saida=$(gget -u "admin:$GRAFANA_SENHA" "$GRAFANA/api/dashboards/uid/$uid")
    [[ $(tail -1 <<<"$saida") == 200 ]] || { falha 16 "dashboard $uid: GET respondeu $(tail -1 <<<"$saida")"; continue; }
    corpo=$(head -n -1 <<<"$saida")
    [[ $(jq -r .dashboard.title <<<"$corpo") == "$titulo" ]] || falha 16 "dashboard $uid: título '$(jq -r .dashboard.title <<<"$corpo")', esperado '$titulo'"
    painel=$(jq '.dashboard.panels|length' <<<"$corpo"); ((painel >= 1)) || falha 16 "dashboard $uid sem painéis"
    [[ $(jq -r .dashboard.time.from <<<"$corpo") == "$intervalo" ]] || falha 16 "dashboard $uid: intervalo padrão '$(jq -r .dashboard.time.from <<<"$corpo")', esperado '$intervalo'"
  done
}
# monta_payload DASHBOARD_JSON DE_MS ATE_MS -> corpo de /api/ds/query, com tudo que o frontend do Grafana trocaria:
# variáveis do dashboard ("servico" vira consultas) e ${__from:date:...} / ${__to:date:...}, em UTC.
monta_payload() {
  local dash=$1 de=$2 ate=$3 vars payload fd td fm tm
  vars=$(jq -c '[(.dashboard.templating.list // [])[]|{name:.name, value:(if .name=="servico" then "consultas" else ((.current.value // .options[0].value // "") | if type=="array" then .[0] else . end) end)}]' <<<"$dash")
  payload=$(jq -c --argjson vars "$vars" --arg de "$de" --arg ate "$ate" '
    def subst: if type=="string" then reduce $vars[] as $v (.; gsub("\\$\\{"+$v.name+"\\}|\\$"+$v.name+"\\b"; ($v.value|tostring)))
               elif type=="object" then map_values(subst) elif type=="array" then map(subst) else . end;
    [.dashboard.panels[]? | select(.targets) | . as $p | .targets[] | . + {datasource:(.datasource // $p.datasource), intervalMs:1000, maxDataPoints:1000} | subst]
    | to_entries | map(.value + {refId:("Q"+(.key|tostring))}) | {queries:., from:$de, to:$ate}' <<<"$dash") || return 1
  fd=$(date -u -d "@$((de / 1000))" +%F); td=$(date -u -d "@$((ate / 1000))" +%F)
  fm=$(date -u -d "@$((de / 1000))" +%Y-%m); tm=$(date -u -d "@$((ate / 1000))" +%Y-%m)
  payload=${payload//'${__from:date:YYYY-MM-DD}'/$fd}
  payload=${payload//'${__to:date:YYYY-MM-DD}'/$td}
  payload=${payload//'${__from:date:YYYY-MM}'/$fm}
  payload=${payload//'${__to:date:YYYY-MM}'/$tm}
  if grep -qF '${__' <<<"$payload"; then echo "ERRO: macro do Grafana sem substituição no painel: $(grep -oE '\$\{__[^}]*\}' <<<"$payload" | sort -u | tr '\n' ' ')" >&2; return 1; fi
  printf '%s' "$payload"
}
# executa as consultas de todos os painéis do dashboard; imprime os valores devolvidos (um por linha)
consultas_do_painel() { # uid de_ms ate_ms
  local dash payload resp n
  dash=$(curl -sS --max-time 20 -u "admin:$GRAFANA_SENHA" "$GRAFANA/api/dashboards/uid/$1")
  payload=$(monta_payload "$dash" "$2" "$3") || return 1
  n=$(jq '.queries|length' <<<"$payload")
  ((n >= 1)) || { echo "ERRO: o dashboard $1 não tem consultas em painéis" >&2; return 1; }
  resp=$(curl -sS --max-time 30 -u "admin:$GRAFANA_SENHA" -H 'Content-Type: application/json' -w $'\n%{http_code}' --data "$payload" "$GRAFANA/api/ds/query")
  [[ $(tail -1 <<<"$resp") == 200 ]] || { echo "ERRO: /api/ds/query respondeu $(tail -1 <<<"$resp"): $(head -n -1 <<<"$resp" | head -c 300)" >&2; return 1; }
  jq -e '[.results[]?|.error // empty]|length==0' <<<"$(head -n -1 <<<"$resp")" >/dev/null || { echo "ERRO: consulta de painel com erro: $(head -n -1 <<<"$resp" | jq -c '[.results[]?|.error // empty]' | head -c 300)" >&2; return 1; }
  head -n -1 <<<"$resp" | jq -r '[.results[]?.frames[]?.data.values[]?[]?]|map(tostring)|.[]'
}
s17() {
  local valores agora d6 d24 msgs m achou
  ((GRAF_OK)) || { falha 17 "$GRAF_MSG"; return; }
  ((CASS_OK)) || { sem_cassandra 17; return; }
  agora=$(($(date +%s) * 1000)); d6=$((agora - 6 * 3600000)); d24=$((agora - 24 * 3600000))
  # logs
  if ! cql_json "SELECT JSON mensagem FROM hospital.logs_aplicacao WHERE servico='consultas' AND dia IN ('$(date -u -d '24 hours ago' +%F)','$(date -u +%F)') AND instante >= '$(ts_utc $(($(date +%s) - 6 * 3600)))' LIMIT 20;"; then
    falha 17 "logs: a leitura de logs_aplicacao falhou: $CQL_ERRO"; msgs=""
  else msgs=$(jq -r '.[].mensagem // empty' <<<"$CQL_JSON"); fi
  if [[ -z $msgs ]]; then ((${#FALHAS[17]} > 0)) || falha 17 "logs: o Cassandra não tem linhas recentes do consultas para comparar"
  elif valores=$(consultas_do_painel logs "$d6" "$agora" 2>&1); then
    [[ $valores != ERRO* ]] || falha 17 "logs: $valores"
    achou=0
    while IFS= read -r m; do [[ -n $m ]] && grep -qF -- "$m" <<<"$valores" && { achou=1; break; }; done <<<"$msgs"
    ((achou)) || falha 17 "logs: nenhuma das 20 mensagens mais recentes do consultas aparece no resultado do painel"
  else falha 17 "logs: $valores"; fi
  # auditoria
  if [[ -z $SENT_ID ]]; then falha 17 "auditoria: não há especialidade sentinela"
  elif valores=$(consultas_do_painel auditoria "$d24" "$agora" 2>&1); then
    [[ $valores != ERRO* ]] || falha 17 "auditoria: $valores"
    grep -qF -- "$SENT_ID" <<<"$valores" || falha 17 "auditoria: o id da especialidade sentinela $SENT_ID não aparece no resultado do painel"
  else falha 17 "auditoria: $valores"; fi
}

# ================================================================ início: ações na API e leitura da auditoria
preparar() {
for dep in docker curl jq; do command -v "$dep" >/dev/null || { echo "FALHOU: falta $dep no PATH" >&2; exit 2; }; done
T0=$(($(date +%s) - 60)); T0TS=$(ts_utc "$T0")
PII=()

CASS_OK=0; CASS_MSG=""
if ! tem_cassandra_no_compose; then CASS_MSG="o compose não tem o serviço cassandra"
elif ! esperar_cassandra 40; then CASS_MSG="o Cassandra não responde ao cqlsh em 40 s"
else CASS_OK=1; fi
GRAF_OK=0; GRAF_MSG=""
if curl -sS --max-time 10 "$GRAFANA/api/health" 2>/dev/null | jq -e '.database' >/dev/null 2>&1; then GRAF_OK=1
else GRAF_MSG="o Grafana não responde em $GRAFANA/api/health"; fi

renova_admin
[[ -n $ADMIN_TOKEN ]] || { echo "FALHOU: não consegui o token do ADMIN em $KEYCLOAK" >&2; exit 2; }
ADMIN_SUB=$(curl -sS --max-time 20 -H "Authorization: Bearer $(kc_admin)" "$KEYCLOAK/admin/realms/hospital/users?username=admin&exact=true" | jq -r '.[0].id')

# ================================================================ ações na API (uma vez; as verificações leem depois)
# 02 especialidade: criar, editar, excluir
ESP1_ID=""
if cria_especialidade "02"; then
  ESP1_ID=$ESP_ID
  acao "02" 200 PUT "/especialidades/$ESP1_ID" "$ADMIN_TOKEN" "$(jq -n --arg n "Smoke Esp Editada $(tok)" '{nome:$n}')"
  acao "02" 204 DELETE "/especialidades/$ESP1_ID" "$ADMIN_TOKEN"
fi
# especialidade que permanece, para médicos
cria_especialidade "03 09"; ESP2_ID=$ESP_ID; ESP2_NOME=$ESP_NOME
# 03 médico: criar, editar, excluir
MED1_ID=""
if [[ -n $ESP2_ID ]] && cria_medico "03" "$ESP2_ID"; then
  MED1_ID=$MED_ID
  acao "03" 200 PUT "/medicos/$MED1_ID" "$ADMIN_TOKEN" "$(jq -n --arg n "Smoke Medico Editado $(tok)" --arg e "$ESP2_ID" '{nome:$n,especialidadeId:$e}')"
  acao "03" 204 DELETE "/medicos/$MED1_ID" "$ADMIN_TOKEN"
fi
# médico que permanece, para consultas
MED2_ID=""
[[ -n $ESP2_ID ]] && cria_medico "07 08 09" "$ESP2_ID" && MED2_ID=$MED_ID

# 04 e 05: paciente A criado, editado por /me e excluído por /me (06)
PA_ID=""; PA_SUB=""
if cria_paciente "04 05 06"; then
  PA_ID=$PAC_ID; PA_SUB=$PAC_SUB; PA_TOKEN=$PAC_TOKEN
  acao "05" 200 PUT /pacientes/me "$PA_TOKEN" "$(jq -n --arg n "Smoke Editado A $(tok)" --arg t "$(telefone)" '{nome:$n,telefone:$t}')"
  PII+=("$(jq -r .nome <<<"$HTTP_BODY")" "$(jq -r '.nome|split(" ")|last' <<<"$HTTP_BODY")" "$(jq -r .telefone <<<"$HTTP_BODY")")
  acao "06" 204 DELETE /pacientes/me "$PA_TOKEN"
fi
# paciente B: editado e excluído pelo ADMIN
PB_ID=""
if cria_paciente "05 06"; then
  PB_ID=$PAC_ID
  acao "05" 200 PUT "/pacientes/$PB_ID" "$ADMIN_TOKEN" "$(jq -n --arg n "Smoke Editado B $(tok)" --arg t "$(telefone)" '{nome:$n,telefone:$t}')"
  PII+=("$(jq -r .nome <<<"$HTTP_BODY")" "$(jq -r '.nome|split(" ")|last' <<<"$HTTP_BODY")" "$(jq -r .telefone <<<"$HTTP_BODY")")
  acao "06" 204 DELETE "/pacientes/$PB_ID" "$ADMIN_TOKEN"
fi
# paciente C: dono das consultas
PC_ID=""; C1=""; C2=""; C3=""; C4=""; C5=""
if cria_paciente "07 08 09"; then
  PC_ID=$PAC_ID; PC_SUB=$PAC_SUB; PC_TOKEN=$PAC_TOKEN; PC_CPF=$PAC_CPF
  if [[ -n $MED2_ID ]]; then
    agenda "07" "$PC_TOKEN" "$MED2_ID" 48 && { C1=$CONS_ID; [[ $CONS_STATUS == AGENDADA ]] || falha 07 "a consulta $C1 deveria ficar AGENDADA, ficou $CONS_STATUS"; }
    agenda "07" "$PC_TOKEN" "$(uuid)" 49 && { C2=$CONS_ID; [[ $CONS_STATUS == REJEITADA && $CONS_MOTIVO == MEDICO_NAO_ENCONTRADO ]] || falha 07 "a consulta $C2 deveria ficar REJEITADA/MEDICO_NAO_ENCONTRADO, ficou $CONS_STATUS/$CONS_MOTIVO"; }
    if agenda "08" "$PC_TOKEN" "$MED2_ID" 50; then C3=$CONS_ID; acao "08" 200 POST "/consultas/$C3/cancelar" "$PC_TOKEN" || C3=""; fi
    if agenda "08" "$PC_TOKEN" "$MED2_ID" 51; then C4=$CONS_ID; acao "08" 200 POST "/consultas/$C4/cancelar" "$ADMIN_TOKEN" || C4=""; fi
    if agenda "09" "$PC_TOKEN" "$MED2_ID" 3; then C5=$CONS_ID; acao "09" 422 POST "/consultas/$C5/cancelar" "$PC_TOKEN"; fi
  fi
fi

# 09 recusas
PD_SUB=""; MD_SUB=""; PE_SUB=""; PF_SUB=""; U404=$(uuid); ESP_DUP=""
if novo_usuario PACIENTE; then PD_SUB=$USR_SUB; acao "09" 400 POST /pacientes/me "$USR_TOKEN" "$(jq -n --arg n "Smoke Recusado $(tok)" --arg t "$(telefone)" '{nome:$n,cpf:"123",telefone:$t}')"; else falha 09 "não criei o usuário PACIENTE do caso 400"; fi
if novo_usuario MEDICO; then MD_SUB=$USR_SUB; acao "09" 403 POST /especialidades "$USR_TOKEN" '{"nome":"Smoke Proibida"}'; else falha 09 "não criei o usuário MEDICO do caso 403"; fi
if novo_usuario PACIENTE; then PE_SUB=$USR_SUB; acao "09" 404 POST "/consultas/$U404/cancelar" "$USR_TOKEN"; else falha 09 "não criei o usuário PACIENTE do caso 404"; fi
acao "09" 404 PUT "/especialidades/$U404" "$ADMIN_TOKEN" '{"nome":"Smoke Inexistente"}'
[[ -n $ESP2_NOME ]] && acao "09" 409 POST /especialidades "$ADMIN_TOKEN" "$(jq -n --arg n "$ESP2_NOME" '{nome:$n}')"
if [[ -n ${PC_CPF-} ]] && novo_usuario PACIENTE; then
  PF_SUB=$USR_SUB
  PF_NOME="Smoke Duplicado $(tok)"; PF_TEL=$(telefone); PII+=("$PF_NOME" "${PF_NOME##* }" "$PF_TEL" "${PF_TEL#+}")
  acao "09" 409 POST /pacientes/me "$USR_TOKEN" "$(jq -n --arg n "$PF_NOME" --arg c "$PC_CPF" --arg t "$PF_TEL" '{nome:$n,cpf:$c,telefone:$t}')"
fi

# sentinela: uma especialidade criada depois de tudo; só quando ela aparece as ausências e contagens valem
SENT_ID=""
cria_especialidade "09" && SENT_ID=$ESP_ID
AUD='[]'; LOGS='[]'; AUD_OK=0; AUD_ERRO='não lida'; LOGS_OK=0; LOGS_ERRO='não lidos'
if ((CASS_OK)) && [[ -n $SENT_ID ]]; then
  esperar_aud "$SENT_ID" 90 || { SENT_PERDIDO=1; }
fi
SENT_PERDIDO=${SENT_PERDIDO:-0}
}

# SMOKE_SOURCE_ONLY=1 carrega só as funções (para testar o script)
[[ -n ${SMOKE_SOURCE_ONLY-} ]] && return 0 2>/dev/null

# ================================================================ execução
preparar
s01; s02; s03; s04; s05; s06; s07; s08; s09; s10; s11
s14; s15; s16; s17
s12
s13

# ================================================================ relatório
total=0
for id in "${IDS[@]}"; do
  if [[ -n ${FALHAS[$id]-} ]]; then
    echo "FALHOU @SMOKE-006-$id ${DESCR[$id]}"; printf '%s' "${FALHAS[$id]}"; total=$((total + 1))
  else
    echo "ok @SMOKE-006-$id ${DESCR[$id]}"
  fi
done
((total == 0)) || echo "$total cenário(s) falharam"
exit $((total > 0))
