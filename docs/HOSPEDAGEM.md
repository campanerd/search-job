# Hospedar o rumo

O caminho mais simples é **um servidor pequeno** (1 vCPU e 2 GB de memória bastam para começar) com Docker, rodando tudo com o
[`docker-compose.prod.yml`](../docker-compose.prod.yml): banco, back, front e HTTPS. Um servidor sempre ligado também serve para
a busca diária de vagas, que não roda em hospedagem que "dorme" sem visitas.

## Antes de abrir para outras pessoas

- [ ] **Termos de uso das fontes.** Ligue só as fontes que permitem esse uso. A freehire pede plano pago e licença para hospedar
      para outras pessoas; a autorização do Meu Padrinho precisa estar por escrito; os termos da API BR precisam ser conferidos.
- [ ] **IA.** O currículo e os textos do perfil vão para o provedor de IA configurado. Conte isso às pessoas e confira a política de dados dele.
- [ ] **Segredos novos.** Gere outro `JWT_SECRET`, `SYNC_TOKEN` e senha do banco; não reaproveite os do seu computador.
- [ ] **Cópia do banco.** Combine onde ficam as cópias (veja abaixo) e teste restaurar uma.

## Passo a passo

1. Aponte o domínio (registro `A`) para o IP do servidor e deixe abertas só as portas 80, 443 e a do SSH.
2. No servidor, com o Docker instalado, baixe os dois repositórios lado a lado:

   ```bash
   git clone https://github.com/campanerd/search-job.git
   git clone https://github.com/campanerd/search-job-web.git
   cd search-job
   cp .env.example .env && chmod 600 .env
   ```

3. Preencha o `.env`. O mínimo é `JWT_SECRET`, `POSTGRES_PASSWORD` e `DOMAIN`. O resto é opcional e fica desligado.
4. Suba tudo:

   ```bash
   docker compose -f docker-compose.prod.yml --profile https up -d --build
   ```

5. Abra `https://seu-dominio`, crie a sua conta e vire ADMIN (só o primeiro é feito à mão; os outros, na tela de administração):

   ```bash
   docker compose -f docker-compose.prod.yml exec postgres psql -U searchjob -d searchjob \
     -c "UPDATE app_user SET role = 'ADMIN' WHERE email = 'seu-email';"
   ```

   Saia e entre de novo para o papel novo valer.

## Recursos opcionais

| Recurso | O que preencher | Onde conseguir |
| --- | --- | --- |
| Esqueci minha senha | `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `MAIL_FROM` e `PUBLIC_URL` | Um serviço de envio de e-mail (SMTP com STARTTLS, porta 587) |
| Entrar com o Google | `GOOGLE_CLIENT_ID` | Google Cloud Console > Credenciais > ID do cliente OAuth "Aplicativo da Web", com o endereço do front em "Origens JavaScript autorizadas" |
| IA | `AI_ENABLED=true` e `AI_API_KEY` | O provedor de IA (compatível com a API da OpenAI) |
| Busca diária de vagas | `SYNC_SCHEDULE_ENABLED=true` e as fontes `SYNC_..._ENABLED=true` | Já vem pronto |

## No dia a dia

Atualizar (as migrações do banco rodam sozinhas quando o back sobe):

```bash
git pull && git -C ../search-job-web pull
docker compose -f docker-compose.prod.yml --profile https up -d --build
```

Copiar o banco (guarde a cópia fora do servidor) e restaurar num banco vazio:

```bash
docker compose -f docker-compose.prod.yml exec -T postgres pg_dump -U searchjob -Fc searchjob > rumo.dump
docker compose -f docker-compose.prod.yml exec -T postgres pg_restore -U searchjob -d searchjob --clean --if-exists < rumo.dump
```

Ver o que está acontecendo:

```bash
docker compose -f docker-compose.prod.yml logs -f back
```

## Em outra hospedagem

As duas imagens funcionam separadas (Render, Railway, Fly...), com um Postgres gerenciado:

- **Back**: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` e `JWT_SECRET`. A porta vem de `PORT`.
  A conexão com o banco exige TLS. A saúde do app responde em `/health`.
- **Front**: `BACKEND_URL` com o endereço do back. O navegador só fala com o front, que repassa `/api`; por isso o cookie de login
  funciona e o back não precisa de CORS.
- **Limite de tentativas de login**: é por IP, lido do `X-Forwarded-For`. O back só confia em proxies de rede interna; se a hospedagem
  usa proxies com IP público, todo mundo aparece com o mesmo IP e divide o limite. Nesse caso, informe a faixa deles em
  `SERVER_TOMCAT_REMOTEIP_TRUSTED_PROXIES` (expressão regular).
- **Se o serviço dorme sem visitas**, a busca diária não roda. Use um agendador externo chamando `POST /api/sync` com o cabeçalho
  `X-Sync-Token`.
