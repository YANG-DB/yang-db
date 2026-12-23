# Terraform: the 1 TB benchmark cluster (part 1 of 2)

Status: **written 2026-12-22, never applied.** `terraform plan` and `apply` have not been run against any account;
nothing here has been seen working on AWS. The plan it implements, and why each choice: [SIZING_1TB.md](../../../../benchmarks/SIZING_1TB.md).

This module creates the parts of the 1 TB run that hold the data:

| File | What |
|---|---|
| `network.tf` | A VPC, one private subnet per AZ (`az_count`, default 3), an S3 gateway endpoint, and by default one NAT gateway in a small public subnet. SSM interface endpoints (`ssm`, `ssmmessages`, `ec2messages`) are optional |
| `security.tf` | Groups for engines, loaders and the domain. The domain accepts HTTPS from the engine group only; no group opens port 22 |
| `domain.tf` | The OpenSearch domain: VPC only, zone aware over `az_count` AZs, `data_node_count` (default 9) data nodes, 3 dedicated masters, gp3, encryption at rest and node-to-node, HTTPS enforced (TLS 1.2 minimum), an IAM access policy naming the engine role. Two preconditions: nodes a multiple of `az_count`, and enough storage (the sizing rule below) |
| `iam.tf` | The engine role and instance profile: SigV4 HTTP actions on this domain (the same list as `yangdb-ecs.yaml`'s task role, [aws.md Step 1](../../../aws.md#step-1-access-for-the-engine)) and `AmazonSSMManagedInstanceCore`. No access keys, no SSH key pair. Optionally the OpenSearch service-linked role |
| `budget.tf` | A monthly cost budget with email alerts on actual and forecast spend |
| `outputs.tf` | Only what part 2 reads (below) |

Part 2 (a later pull request) adds the engine and loader instances, the internal load balancer and a manually
dispatched workflow that applies, runs, collects and destroys.

## Choices, and why

- **NAT gateway on by default.** Engines pull `ghcr.io/yang-db/yang.db` and loaders install packages, which needs
  internet egress from the private subnets; the same path carries SSM traffic (AWS lists outbound HTTPS to the SSM
  endpoints as the alternative to interface endpoints:
  [SSM VPC endpoints](https://docs.aws.amazon.com/systems-manager/latest/userguide/setup-create-vpc.html)). One NAT
  gateway, in the first AZ, not one per AZ: a benchmark tolerates losing egress with that AZ, and each NAT gateway is
  billed per hour (look up). With `nat_gateway = false` set `ssm_endpoints = true` and get the image in another way
  (for example an ECR copy, not built here).
- **IAM access policy, fine-grained access control off.** One apply then gives a domain the engine can use. With FGAC
  on, the engine role must also be mapped to a security role through the domain's API, and a VPC domain's API is
  reachable only from inside the VPC. The cost: IAM can't tell a read from a write ([aws.md Step 1](../../../aws.md#step-1-access-for-the-engine)),
  so the engine role has full HTTP access to this domain. Acceptable for generated benchmark rows; use FGAC for real
  data.
- **`allowed_principal_arns`** adds IAM principals to the access policy, but the domain's security group admits
  only the engine group, so such a principal must call from an instance in that group.
- **A first apply may fail with an invalid-principal error** on the domain's access policy if IAM has not yet
  propagated the new engine role (eventual consistency; not seen here, never applied). Run `apply` again.
- **Security group rules are separate resources** (`aws_vpc_security_group_*_rule`), not inline blocks, so part 2 can
  add rules on the same groups.
- **VPC only.** AWS: a domain created in a VPC can't later be switched to a public endpoint
  ([VPC domains, limitations](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/vpc.html#limitations)).
- **Subnet size.** A VPC domain reserves `ceil(data_nodes / AZs) x 3` addresses per subnet
  ([reserving IP addresses](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/vpc.html#reserving-ip-vpc-endpoints)):
  9 for the default. Each private subnet is a `/20`.
- **Storage check.** `ebs_volume_gib x (data_node_count - 1) x 0.95 x 0.8 >= target_total_gib`: the 5% OS and 20%
  service reserves of [AWS storage sizing](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp-storage.html)
  (the 20% is capped at 20 GiB per node, so this is conservative), and one node may be lost. That is the floor; the default is sized
  for losing a whole AZ (SIZING_1TB.md section 2): 250 GiB, where 6 x 250 x 0.76 = 1,140 GiB >= 1,024. Arithmetic,
  not measured.
- **Shards are per index**, set by the engine (`opensearch.index.shards`, `opensearch.index.replicas`,
  [aws.md, Index settings](../../../aws.md#index-settings)); the module only computes the suggested count
  (`index_primary_shards`, 18 for the defaults).
- **Budget is account-wide.** A budget filtered on the `yangdb-run` tag reads zero until that tag is activated as a
  cost allocation tag ([AWS docs](https://docs.aws.amazon.com/awsaccountbilling/latest/aboutv2/activating-tags.html)),
  so it would never alert. Activate the tag and add a filter if the account runs other things.

## Outputs (what part 2 reads)

| Output | Use |
|---|---|
| `vpc_id` | Load balancer target group |
| `private_subnet_ids` | One per AZ, in AZ order: one engine per subnet, loaders, the internal load balancer |
| `engine_security_group_id`, `loader_security_group_id`, `domain_security_group_id` | Attach to the instances; part 2 adds the load balancer's group and the engine ingress rules on these ids |
| `domain_endpoint` (sensitive) | The engine's `opensearch.hosts`. `terraform output -raw domain_endpoint` prints it: don't paste it into issues, logs or commits |
| `engine_role_name`, `engine_instance_profile_name` | The engine instances' profile |
| `index_primary_shards` | `opensearch.index.shards` for the loaded index |

## Cost

**No cost has been measured.** Every line (data nodes, masters, gp3, the NAT gateway hours and data, interface
endpoints if on) bills per hour from creation until it is deleted. Look prices up for your region:
[OpenSearch Service pricing](https://aws.amazon.com/opensearch-service/pricing/),
[VPC pricing (NAT gateway, endpoints)](https://aws.amazon.com/vpc/pricing/), [AWS pricing calculator](https://calculator.aws/).
Set `budget_limit_usd` from that lookup, not from the placeholder in `example.tfvars`. A domain this size also takes
a long time to create and delete (not measured here); count those hours.

## State

Commit `.terraform.lock.hcl` after your first `terraform init` (it pins the provider versions; not committed yet
because nobody has run `init` for this module outside CI).

No backend is configured, so `terraform init` keeps state in a local `terraform.tfstate`. State holds the account id,
ARNs and the domain endpoint: **never commit it** (`.gitignore` here excludes it). For anything shared (part 2's
workflow), keep state in **your own** S3 bucket, versioned, encrypted, private, with locking, set in a backend file
outside the repository:

```
terraform init -backend-config=/path/outside/repo/backend.hcl
```

(`backend.hcl`: `bucket`, `key`, `region`, `encrypt = true`, `use_lockfile = true` on Terraform 1.10+; see the
[S3 backend docs](https://developer.hashicorp.com/terraform/language/backend/s3). Adding the backend block itself is
part 2's job.)

## Use

```
cd docs/deploy/aws/terraform/1tb
cp example.tfvars /path/outside/repo/run.tfvars     # edit: region, name_prefix, budget, emails
terraform init
terraform plan  -var-file=/path/outside/repo/run.tfvars -out=/path/outside/repo/run.tfplan
terraform apply /path/outside/repo/run.tfplan
```

Prerequisites, check before applying: the region has 3 AZs; the account's OpenSearch node limit (Graviton: default
limit 80, [quotas](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/limits.html#limits-total-node-instance-family))
covers 9 + 3 nodes; `ebs_volume_gib` is under the instance type's EBS maximum on the same quotas page (`r8g.xlarge.search`:
3 TiB); `create_service_linked_role = true` only if the account has never had a VPC domain.

## Destroy checklist

Run it after every run, also after a failed apply (a partial apply still bills):

1. `terraform destroy -var-file=/path/outside/repo/run.tfvars` and wait for it to finish; the domain's deletion
   takes a while.
2. Console, region of the run: OpenSearch Service has no domain named after `name_prefix`.
3. VPC: no NAT gateway left, and the Elastic IP is released (an unattached Elastic IP bills too).
4. EC2: no network interfaces left in the VPC (the domain's interfaces go with it; anything left blocks the VPC delete).
5. Resource search by the tag `yangdb-run = <name_prefix>` (Resource Groups & Tag Editor) returns nothing.
6. The budget is deleted with the rest; if you keep it on purpose, delete it later by hand.
7. Delete the local state and the plan file only after 1-6 are clean (`terraform state list` prints nothing).

Not created here, so not destroyed here: the service-linked role (when `create_service_linked_role = false`), the
state bucket.
