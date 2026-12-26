CREATE SEQUENCE network_seq INCREMENT 50;

CREATE TABLE network (
  id         bigint PRIMARY KEY DEFAULT nextval('network_seq'),
  company_id bigint       NOT NULL UNIQUE REFERENCES company,   -- one network per company
  name       varchar(120) NOT NULL,
  created_at timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE network_member (
  network_id   bigint      NOT NULL REFERENCES network,
  company_id   bigint      NOT NULL REFERENCES company,
  status       varchar(10) NOT NULL DEFAULT 'INVITED' CHECK (status IN ('INVITED','ACTIVE','REJECTED','LEFT')),
  invited_at   timestamptz NOT NULL DEFAULT now(),
  since        timestamptz,
  last_seen_id bigint      NOT NULL DEFAULT 0,
  PRIMARY KEY (network_id, company_id),
  CONSTRAINT active_with_date CHECK (status <> 'ACTIVE' OR since IS NOT NULL)
);
CREATE INDEX network_member_company ON network_member (company_id);
