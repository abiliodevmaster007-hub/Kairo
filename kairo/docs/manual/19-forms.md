# Capítulo 19 — Forms

## O que é
Os componentes `<Form>` e `<FormField>`, apoiados pelo `FormController`, fornecem coordenação declarativa de campos, composição de validadores e proteção automática de campos sensíveis (`password`, `pin`, `cvv`, `token`).

## Porque existe
Validar dezenas de campos manualmente em múltiplos eventos espalha lógica duplicada e cria risco de vazar senhas ou tokens em logs de debug. O `FormController` centraliza regras reutilizáveis e integra-se com o `SecretRedactor`.

## Quando utilizar
Em ecrãs de login, registo, edição de perfil, checkouts e formulários administrativos.

## Como utilizar

### 1. No XML
```xml
<Form id="signupForm" validateOn="blur" onSubmit="submitForm">
  <FormField name="email" label="Email">
    <Input id="emailInput" type="email" value="{email}" onInput="onEmail"/>
  </FormField>
  <FormField name="password" label="Palavra-passe" sensitive="true">
    <Input id="pwInput" type="password" value="{password}" onInput="onPassword"/>
  </FormField>
  <Button id="submitBtn" onClick="submitForm">Criar Conta</Button>
</Form>
```

### 2. Com `FormController` no Java
```java
FormController form = new FormController(FormController.ValidateOn.BLUR);
form.field("email").addValidator(FormController.Validators.compose(
    FormController.Validators.required("Email obrigatório"),
    FormController.Validators.email("Formato inválido")
));
form.field("password").sensitive(true).addValidator(FormController.Validators.compose(
    FormController.Validators.required("Palavra-passe obrigatória"),
    FormController.Validators.minLength(6, "Mínimo de 6 caracteres")
));
```

## Exemplos práticos
Para gerar uma fotografia segura do formulário para telemetria ou debug sem vazar senhas:
```java
Map<String, String> safe = form.safeSnapshot();
// Campos marcados como sensitive=true devolvem "••••••"
```

## Erros comuns
- **Omitir `name="..."` em `<FormField>`:** o atributo `name` é obrigatório para indexar o estado e os erros do campo.
- **Colocar múltiplos filhos diretos em `<FormField>`:** `<FormField>` aceita apenas **1 filho** (`ChildrenPolicy.SINGLE`). Envolva etiqueta + input numa `<Column>` se precisar de vários nós internos.

## Limitações conhecidas
- Validação assíncrona remota (ex: verificar se o email já existe no servidor enquanto digita) deve ser coordenada via `FutureState` no controller, não diretamente dentro de um `Validator` síncrono.
