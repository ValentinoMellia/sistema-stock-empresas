CREATE SEQUENCE company_seq INCREMENT 50;
CREATE SEQUENCE app_user_seq INCREMENT 50;
CREATE SEQUENCE user_invitation_seq INCREMENT 50;

CREATE TABLE company (
  id                 bigint PRIMARY KEY DEFAULT nextval('company_seq'),
  name               varchar(120) NOT NULL,
  cuit               char(11)     NOT NULL UNIQUE CHECK (cuit ~ '^[0-9]{11}$'),
  type               varchar(20)  NOT NULL CHECK (type IN ('MANUFACTURER','DISTRIBUTOR','SUBDISTRIBUTOR','RETAILER')),
  sells_to_companies boolean      NOT NULL,
  delivers           boolean      NOT NULL DEFAULT false,
  suspended_at       timestamptz,
  suspension_reason  varchar(500),
  created_at         timestamptz  NOT NULL DEFAULT now(),
  CONSTRAINT suspension_with_reason CHECK (
    (suspended_at IS NULL AND suspension_reason IS NULL)
    OR (suspended_at IS NOT NULL AND length(trim(coalesce(suspension_reason,''))) > 0))
);

CREATE TABLE app_user (
  id                 bigint PRIMARY KEY DEFAULT nextval('app_user_seq'),
  company_id         bigint REFERENCES company,          -- empty only for the platform administrator
  name               varchar(120) NOT NULL,
  email              varchar(254) NOT NULL UNIQUE CHECK (email = lower(email)),
  phone              varchar(20)  NOT NULL,
  password_hash      varchar(255) NOT NULL,
  role               varchar(15)  NOT NULL CHECK (role IN ('PLATFORM_ADMIN','ADMIN','SUPERVISOR','OPERATOR')),
  email_confirmed_at timestamptz,
  two_factor         boolean      NOT NULL DEFAULT false,
  failed_attempts    int          NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
  locked_until       timestamptz,
  active             boolean      NOT NULL DEFAULT true,
  created_at         timestamptz  NOT NULL DEFAULT now(),
  UNIQUE (id, company_id),
  CONSTRAINT platform_admin_without_company CHECK ((role = 'PLATFORM_ADMIN') = (company_id IS NULL)),
  CONSTRAINT two_factor_needs_email CHECK (NOT two_factor OR email_confirmed_at IS NOT NULL)
);
CREATE INDEX app_user_company ON app_user (company_id);

CREATE TABLE user_invitation (
  id         bigint PRIMARY KEY DEFAULT nextval('user_invitation_seq'),
  company_id bigint       NOT NULL,
  email      varchar(254) NOT NULL CHECK (email = lower(email)),
  role       varchar(15)  NOT NULL CHECK (role IN ('ADMIN','SUPERVISOR','OPERATOR')),
  token_hash char(64)     NOT NULL UNIQUE,
  invited_by bigint       NOT NULL,
  expires_at timestamptz  NOT NULL,
  used_at    timestamptz,
  FOREIGN KEY (invited_by, company_id) REFERENCES app_user (id, company_id)
);
CREATE UNIQUE INDEX user_invitation_pending ON user_invitation (company_id, email) WHERE used_at IS NULL;
