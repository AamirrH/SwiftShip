# Amazon VPC

## 1. In one line

A **Virtual Private Cloud (VPC)** is a private network you define in AWS so you can choose which parts of your app can talk to each other and which can be reached from the internet.

## 2. The problem

A signed-in shopper opens SwiftShip’s product list. Their browser asks for the list. The app needs to read the products from a database.

Only the front door needs to accept the shopper’s request. The database needs to answer the app. If you let anyone on the internet connect to the database, strangers can attempt a login without ever going through SwiftShip’s sign-in checks.

There is already a **default VPC** in many AWS accounts. It is a network AWS sets up for quick starts. You can secure it. The problem is assuming that putting everything in one network automatically gives each part the right access.

**Our goal** is to let the shopper read products through the app while keeping the database unreachable from the internet.

## 3. Analogy

Imagine picking up an order at a warehouse. You give your order number to a receptionist. A staff member checks the stockroom and brings back the result.

| Warehouse | SwiftShip | What it explains |
|---|---|---|
| Fenced site | VPC | The boundary of the network we control |
| Numbered rooms | Private addresses | How staff find the right destination |
| Reception desk | Public entrance to the app | Where a shopper can make a request |
| Staff member | Inventory Service, the part of SwiftShip that reads products | Who actually retrieves the data |
| Stockroom | Product database | Why shoppers do not need direct access |
| Direction signs | Network routes | Where to send something |
| Door access rules | Network access rules | Who may enter, even if they know the way |

**Where it breaks down.** A receptionist might walk into the stockroom. In SwiftShip each server starts its own conversation with the next server. The database sees the app’s connection. It does not automatically know which shopper started the request.

## 4. Key terms

### Addresses and locations

| Term | Meaning | Example in this lesson |
|---|---|---|
| Region | A geographic area where AWS runs infrastructure | `us-east-1` is N. Virginia |
| Availability Zone (AZ) | A group of one or more data centers within a Region with separate power and networking from other zones | Put copies of the app in two zones so one outage need not take down both |
| IP address | A number used to reach a device or server on a network | `10.42.11.8` identifies one connection to our network |
| IPv4 | A way of writing an IP address as four numbers | Each number in `10.42.11.8` is between 0 and 255 |
| Private IP | An address used inside a network that the public internet cannot route to directly | The database could use `10.42.21.37` |
| CIDR block | A short way to write a range of IP addresses | `10.42.0.0/16` covers `10.42.0.0` through `10.42.255.255`. Here the first two numbers stay fixed |
| Subnet | A smaller address range inside a VPC that belongs to one AZ | `10.42.11.0/24` covers `10.42.11.0` through `10.42.11.255` |

### Finding a destination and controlling access

- **Network interface** means a server’s connection to the network. It holds an IP address. Think of a virtual network card.
- **DNS** translates a name into an IP address. A server can look up the database by name instead of remembering its current IP.
- **Packet** means a small piece of data sent across the network. It carries a source and destination address.
- **Route table** means a list of rules for where to send packets. The **local route** delivers packets within the VPC.
- **Internet gateway** connects a VPC to the internet. A **public subnet** has a direct route to it. A **private subnet** does not.
- **Security group** means a set of rules on a network interface that allows specific connections. It remembers allowed connections so replies can come back.
- **Network access control list (ACL)** checks traffic crossing a subnet boundary. It checks each direction separately. A reply must also match an allow rule.

### Reading the request

| Term | Meaning | Example |
|---|---|---|
| Protocol | Rules two computers follow to exchange data | TCP delivers data in order over a connection |
| Port | A number that directs a connection to a particular program | PostgreSQL, our database software, normally listens on TCP port 5432 |
| HTTP | A protocol for web requests and responses | `GET /products` asks the server to return the product list |
| HTTPS | HTTP protected by TLS, which encrypts traffic and lets the client verify the server’s identity | A browser connects to port 443 |
| Load balancer | A server entry point that forwards requests to available app servers | It sends this request to a working copy of SwiftShip’s gateway |
| Application gateway | The part of SwiftShip that checks the shopper’s sign-in and chooses the service for the requested path | Spring Cloud Gateway routes `/products` to Inventory Service |
| JWT | A signed token the app uses as evidence of sign-in | The browser sends it with the request. The gateway checks its signature and validity |
| SQL | A language for asking a database for data | Inventory Service asks for the stored products |
| JSON | A text format for exchanging structured data | The response is a list of products the browser can display |

## 5. How it works

### What AWS builds before the first request

Creating a VPC reserves a range of private addresses for that network. It does not start a server or put the app online. The same range can be reused in another disconnected network. Those two networks cannot directly join through VPC peering, a private link between VPCs, if their ranges overlap.

AWS creates a main route table with a local route for the VPC range, a default security group and a default network ACL. A subnet uses the main route table unless you associate it with another one. The default ACL initially allows traffic both ways. The default security group initially allows incoming traffic from resources using that same group. Sharing it everywhere would allow more connections than the product list needs.

### Follow one successful request

Assume the shopper has signed in. The servers are already running. We follow one fresh connection at each step so you can see every check. A running app can also reuse existing connections.

**1. The browser finds the public entrance.** SwiftShip’s frontend calls `getProducts()`. The browser looks up the API name using DNS. It connects to the public load balancer on TCP 443. TLS protects the request, including the sign-in token. The browser sends `GET /products`.

**2. The load balancer connects to the gateway.** It picks a gateway server that passed its health check, a small test that confirms it can answer requests. It opens a separate connection to the gateway’s private IP. The gateway’s security group must allow the load balancer on the chosen port.

**3. The application decides whether to continue.** The gateway checks the JWT. Without a valid sign-in, it can return HTTP 401, meaning authentication failed. No database connection is required to reject a missing token. With a valid token, the gateway forwards the request to Inventory Service.

**4. Inventory Service asks for the products.** The method `getAllProducts()` calls `getAllInventory()`. That calls `productRepository.findAll()`. The database library turns this operation into a query. The browser never receives a database password.

**5. The network delivers the query.** Suppose Inventory Service is at `10.42.11.8` and the database name resolves to `10.42.21.37`. Both belong to `10.42.0.0/16`. The local route takes the packets to the database subnet. The connection does not need the internet gateway.

The database security group allows TCP 5432 from the inventory server’s group. The server also needs permission to send that traffic. Once connected, the database checks its own login and read permissions. Knowing the address, reaching the port and being allowed to read products are three separate checks.

**6. The result travels back.** PostgreSQL returns rows. The service converts them into product objects for the response. The gateway and load balancer forward the result. The browser reads the JSON and displays the products. Each reply returns over its own connection.

> **Why the reply works**
>
> The inventory server might choose temporary port 51000 to contact database port 5432. The reply goes from 5432 back to 51000. The security groups remember the connection. The subnet ACLs still check that return traffic.

## 6. In my project

**Confirmed in the source.** SwiftShip already has the authenticated product route. Follow these files in the [repository snapshot](https://github.com/AamirrH/SwiftShip/tree/013ac010c7b573549d867d5416a0f60e63b55203) in order.

1. [Frontend API client](https://github.com/AamirrH/SwiftShip/blob/013ac010c7b573549d867d5416a0f60e63b55203/Frontend-Service/src/lib/api.js#L123) requests `/products`.
2. [Authentication filter](https://github.com/AamirrH/SwiftShip/blob/013ac010c7b573549d867d5416a0f60e63b55203/API-Gateway/src/main/java/com/code/prodapp/apigateway/filters/AuthenticationFilter.java) checks the token. The [route list](https://github.com/AamirrH/SwiftShip/blob/013ac010c7b573549d867d5416a0f60e63b55203/README.md) identifies Inventory Service as the destination.
3. [Product controller](https://github.com/AamirrH/SwiftShip/blob/013ac010c7b573549d867d5416a0f60e63b55203/Inventory-Service/src/main/java/com/code/prodapp/inventoryservice/controllers/ProductController.java#L42) accepts the request.
4. [Product service](https://github.com/AamirrH/SwiftShip/blob/013ac010c7b573549d867d5416a0f60e63b55203/Inventory-Service/src/main/java/com/code/prodapp/inventoryservice/service/ProductService.java#L38) reads the products.

**Proposed for AWS.** One custom VPC named `swiftship-vpc` in one Region. The planned layout has two zones, with a public subnet, a private app subnet and an isolated database subnet in each. Isolated means there is no route outside the VPC. Only the load balancer needs public access. This lesson creates only the VPC if approved.

**Alternative rejected for this walkthrough.** We could reuse the default VPC. That saves setup time, but its existing routes and resources complicate the exercise and cleanup. A separate network lets us explain each connection and remove only the demo later.

## 7. Diagram

The labels show the protocol and the server port. Replies use the same connection. The addresses are examples. Both [gateway](https://github.com/AamirrH/SwiftShip/blob/013ac010c7b573549d867d5416a0f60e63b55203/API-Gateway/Dockerfile) and [inventory](https://github.com/AamirrH/SwiftShip/blob/013ac010c7b573549d867d5416a0f60e63b55203/Inventory-Service/Dockerfile) Dockerfiles advertise 8080. That is a hint, not proof of the live port. Separate IPs let both servers use 8080. Verify both listeners before configuring access.

```mermaid
flowchart LR
    B["Shopper's browser"]
    subgraph V["SwiftShip VPC · 10.42.0.0/16"]
        L["Public entrance<br/>Load balancer"]
        G["Private app server<br/>Spring gateway"]
        I["Inventory Service<br/>10.42.11.8"]
        D[("Private PostgreSQL<br/>10.42.21.37")]
    end
    B <-->|"HTTPS · TCP 443"| L
    L <-->|"HTTP · TCP 8080"| G
    G <-->|"HTTP · TCP 8080"| I
    I <-->|"PostgreSQL · TCP 5432"| D
```

The diagram assumes HTTPS ends at the public entrance. The internal HTTP hops shown are unencrypted. A private IP alone provides no encryption. For sensitive traffic, configure TLS on internal connections and verify server certificates before sending real data.

## 8. Implementation

**Scope:** One empty VPC. No servers, database, public addresses or gateways. The diagram is the eventual design. An empty VPC cannot serve `GET /products`.

> **Approval gate**
>
> The first checks only read information. Get explicit approval before creating the VPC, changing its DNS settings or deleting anything. Choose **one** creation path. Running both can create duplicate networks.

### First check the account, Region and address range

Use Windows PowerShell. The AWS command-line interface (CLI) is the `aws` program. A profile is a saved sign-in configuration. The commands below use the `swiftship` profile from Phase 1. The AWS CLI groups VPC commands under `ec2`. That command name does not launch a server.

```powershell
$Region = 'us-east-1'
$Profile = 'swiftship'

aws sts get-caller-identity --profile $Profile --query Arn --output text
aws ec2 describe-vpcs --profile $Profile --region $Region --query 'Vpcs[].{Network:VpcId,Range:CidrBlock,Default:IsDefault}' --output table
```

- `$Region` and `$Profile` are local PowerShell variables. The chosen Region is a proposal. Use the same approved Region throughout.
- `sts get-caller-identity` reports the current sign-in. `--profile` selects the saved login. `--query Arn` keeps the identity label. `--output text` prints it without JSON formatting.
- Verify locally that the identity belongs to the **project** account and includes `SwiftShip-DeveloperRole`. Keep the output out of screenshots.
- `describe-vpcs` lists networks. `--region` selects where to look. The second `--query` selects the VPC ID, primary address range and default flag for each network. `--output table` makes them easy to compare.
- Check secondary ranges in the console too. Compare with networks you may connect later, including office or home networks. If `10.42.0.0/16` overlaps one of those, stop and choose a different range. If a SwiftShip VPC already exists, inspect it before creating anything.

### Option A · AWS Console

1. Open **VPC → Your VPCs** in the project account. Check the Region at the top. Choose **Create VPC**.
2. Set the fields below. Stop at the review screen until creation is approved.

| Setting | Value | Why |
|---|---|---|
| Resources to create | VPC only | We will learn the other network pieces separately |
| Name tag | `swiftship-vpc` | A tag is a label. It helps us find the network but is not unique |
| IPv4 CIDR | Manual input, `10.42.0.0/16` | Room for the six planned subnets and future additions |
| IPv6 | No IPv6 CIDR block | IPv6 is a second address format. This example follows only IPv4 |
| Tenancy | Default | No requirement for hardware reserved for a single customer |
| Additional tags | `Project=SwiftShip`, `Environment=Development` | Distinguish the demo from unrelated resources |

3. After approval, choose **Create VPC**. Expect a VPC ID beginning with `vpc-` and a state of **Available** after creation. Save the ID locally. Confirm **Default VPC** is **No**.
4. Under **Details**, inspect **DNS resolution** and **DNS hostnames**. Resolution lets servers ask AWS for an address by name. Hostnames support AWS-assigned names for eligible servers and certain private DNS features. Turning this on does not publish a SwiftShip domain.
5. For a new custom VPC, resolution is normally enabled and hostnames disabled. After DNS changes are approved, choose **Actions → Edit VPC settings**. Enable resolution and hostnames, then save. If both already show enabled, skip the edit.

### Option B · PowerShell instead of the Console

After approval, run this once in the same window as the checks above. A PowerShell backtick continues the command on the next line.

```powershell
$VpcId = aws ec2 create-vpc --profile $Profile --region $Region `
  --cidr-block 10.42.0.0/16 --instance-tenancy default `
  --tag-specifications 'ResourceType=vpc,Tags=[{Key=Name,Value=swiftship-vpc},{Key=Project,Value=SwiftShip},{Key=Environment,Value=Development}]' `
  --query 'Vpc.VpcId' --output text
if ($LASTEXITCODE -ne 0 -or $VpcId -notmatch '^vpc-[0-9a-f]+$') { throw 'Check Your VPCs before retrying.' }
$VpcId
aws ec2 wait vpc-available --vpc-ids $VpcId --profile $Profile --region $Region
if ($LASTEXITCODE -ne 0) { throw 'Check the VPC state before continuing.' }
```

- `create-vpc` requests a network. `--cidr-block` sets its address range. `--instance-tenancy default` keeps the standard hardware setting. Omitting the IPv6 options leaves this VPC IPv4-only.
- `--tag-specifications` applies all three labels to the VPC when it is created.
- `--query 'Vpc.VpcId'` selects the new ID. PowerShell saves it in `$VpcId`. The guard stops if AWS reports an error or the response does not look like an ID.
- `wait vpc-available` checks the state until it becomes available or the wait times out. `--vpc-ids` limits that check to the returned ID. A successful wait prints nothing. **A timeout does not prove creation failed.** Look up the VPC before retrying.

After separate approval for the DNS settings, use only the commands needed. AWS requires separate requests. Enable resolution first.

```powershell
aws ec2 modify-vpc-attribute --vpc-id $VpcId --enable-dns-support --profile $Profile --region $Region
if ($LASTEXITCODE -ne 0) { throw 'Check DNS resolution before continuing.' }
aws ec2 modify-vpc-attribute --vpc-id $VpcId --enable-dns-hostnames --profile $Profile --region $Region
```

`modify-vpc-attribute` edits a single setting. `--vpc-id` identifies one network. `--enable-dns-support` enables name resolution and `--enable-dns-hostnames` enables hostname support. Success normally produces no text. Verify by reading the settings back.

### Verify either path

If you used the console, run `$VpcId = Read-Host 'Enter the new VPC ID'` first. Use the profile and Region variables from the read-only checks.

```powershell
aws ec2 describe-vpcs --vpc-ids $VpcId --profile $Profile --region $Region --query 'Vpcs[0].[State,CidrBlock,IsDefault]' --output text
aws ec2 describe-vpc-attribute --vpc-id $VpcId --attribute enableDnsSupport --profile $Profile --region $Region --query 'EnableDnsSupport.Value' --output text
aws ec2 describe-vpc-attribute --vpc-id $VpcId --attribute enableDnsHostnames --profile $Profile --region $Region --query 'EnableDnsHostnames.Value' --output text
aws ec2 describe-subnets --filters "Name=vpc-id,Values=$VpcId" --profile $Profile --region $Region --query 'length(Subnets)' --output text
```

| Check | Expected output | What the command reads |
|---|---|---|
| VPC | `available  10.42.0.0/16  False` | `[0]` selects the first matching network and the next list selects its three fields |
| DNS resolution | `True` | `--attribute` selects a setting. `.Value` extracts its on/off value |
| DNS hostnames | `True` | Reads the second setting independently |
| Subnets | `0` immediately after this lab | `--filters` matches this VPC only. `length(Subnets)` counts the results |

**Stop here.** These checks prove the network exists with the planned settings. They cannot prove a server can answer a request.

Sources: [Create a VPC](https://docs.aws.amazon.com/vpc/latest/userguide/create-vpc.html) · [DNS settings](https://docs.aws.amazon.com/vpc/latest/userguide/AmazonDNS-concepts.html) · [CLI creation](https://docs.aws.amazon.com/cli/latest/reference/ec2/create-vpc.html) · [CLI DNS changes](https://docs.aws.amazon.com/cli/latest/reference/ec2/modify-vpc-attribute.html)

## 9. Trace it yourself

<details>
<summary>1. What happens if the shopper sends GET /products without the sign-in token?</summary>

The browser can still reach the gateway. Its authentication filter returns HTTP 401 before forwarding the request. Opening a database port cannot fix a missing token.

</details>

<details>
<summary>2. What happens if Inventory Service can look up the database name but cannot connect to port 5432?</summary>

DNS worked. A fresh database connection may time out. Check which IP the name returned, the server’s outgoing rules, the database’s incoming rules and both subnet ACLs. The customer may see an error instead of a product list. The exact status depends on error handling.

</details>

<details>
<summary>3. What happens if the database has no route to the internet?</summary>

The product query can still succeed. Both private addresses match the VPC’s local route. The database sends rows to Inventory Service. It never needs to contact the browser.

</details>

<details>
<summary>4. What happens if the database refuses the login after the network connection succeeds?</summary>

The database answered. The app reached the right layer to attempt authentication. Check the configured database name, user and credentials privately. Expanding network access would leave the login failure in place.

</details>

## 10. Break and fix

Use these as paper exercises. No live settings need to be broken.

| Symptom | Likely cause | How to check | Smallest fix |
|---|---|---|---|
| The VPC is missing from the list | Different Region or account | Compare the console selection with the CLI identity and Region | Select the intended account and Region before retrying |
| AWS reports `VpcLimitExceeded` | The Region has reached its VPC quota | Compare existing networks against the account’s applied limit | Reuse an approved lab network or request a quota increase |
| DNS hostnames cannot be enabled | DNS resolution is off | Read `enableDnsSupport` | With approval, enable resolution first |
| Product lookup reports an unknown database host | Wrong name or unavailable DNS | Compare the configured name with the database endpoint and test from the app server | Correct the name or resolver setting |
| SQL connection times out after switching app servers | The replacement lacks the intended security group | Compare the old and new server groups with the database rule | Attach the intended group after approval. Keep 5432 private |
| VPC deletion reports a dependency | An attached network interface is still in use | Filter **Network interfaces** by VPC ID and identify its owner | Remove the approved demo resource that owns it and wait for release |

## 11. Security, cost and cleanup

### Security

IAM controls who can manage AWS resources. The VPC’s routes and filters control network reachability. SwiftShip’s gateway checks the shopper. PostgreSQL checks the application’s database login. Success at one layer does not grant access at the others.

Keep the database private. Allow TCP 5432 only from approved database clients. Use test data. Do not record tokens, connection strings or account identifiers.

### Limits and prices

| Item | AWS documentation | What it means here |
|---|---|---|
| IPv4 block | /16 through /28 for a standard VPC range | Our /16 contains 65,536 addresses before subnet reservations |
| VPCs per Region | 5 by default, adjustable | Check the applied quota before creating another |
| Subnets per VPC | 200 by default, adjustable | Our eventual plan uses six |
| VPC itself | No additional charge | The empty network has no hourly VPC fee |
| Standard AWS public IPv4 address | $0.005 per address per hour, in use or idle | Two addresses for four hours would cost $0.04 before credits. This lab allocates none |

A later deployment may also pay for servers, load balancing, outbound internet access, data transfer and logs. The empty VPC price does not estimate a running SwiftShip deployment. I could not verify your account’s applied quotas, credit coverage, Region permissions or live settings. The CLI examples were checked against documentation and were not run against AWS.

Sources: [Address limits](https://docs.aws.amazon.com/vpc/latest/userguide/vpc-cidr-blocks.html) · [VPC quotas](https://docs.aws.amazon.com/vpc/latest/userguide/amazon-vpc-limits.html) · [What AWS charges for](https://docs.aws.amazon.com/vpc/latest/userguide/what-is-amazon-vpc.html) · [Public IPv4 pricing](https://aws.amazon.com/vpc/pricing/)

### Deletion order

**If continuing the course, keep the VPC.** For an empty lab, verify the ID, tags, Region, non-default flag and absence of workloads. Get explicit deletion approval. In **Your VPCs → Actions → Delete VPC**, inspect the dependency list before confirming. Stop if anything unexpected appears.

For the eventual populated demo, work from the applications back to the network. Get approval for the exact resources and the database backup plan first.

1. Stop new requests and stop the app workloads. Disable anything that would restart them.
2. Remove the demo load balancer and other services that own network interfaces. Protect any data that must survive before removing a database.
3. Remove dependent routes and outbound gateways. Release any public addresses reserved for the demo separately. Wait for managed network interfaces to disappear.
4. Remove custom network rules and references, detach the internet gateway and remove demo subnets, custom route tables and custom ACLs. The VPC’s default group, main default table and default ACL can remain for VPC deletion.
5. Delete the verified custom VPC last. Confirm its ID disappears. Check for retained backups, public addresses and logs separately when billing data refreshes.

[AWS deletion requirements](https://docs.aws.amazon.com/vpc/latest/userguide/delete-vpc.html)

## 12. Revision

### Five points to remember

1. A VPC spans a Region. Each subnet belongs to one zone.
2. A CIDR block sets the address range. It grants no access.
3. The local route carries private traffic between the app and the database.
4. A security group remembers connections. An ACL checks both directions.
5. A successful product request requires network access, a valid shopper token and database permissions.

### Five interview questions

**1. Why create a custom VPC for SwiftShip?**

We want one public entrance and private application and database servers. A custom VPC makes the address plan and cleanup independent of existing workloads.

**2. Can two servers in the same VPC always communicate?**

No. The local route normally provides a path. The traffic rules must allow the connection and the destination program must be listening.

**3. Why can an AWS administrator see a database in the console but fail to connect to it?**

Viewing database information uses AWS permissions. Opening a database connection also requires a reachable network address, an allowed port and database credentials.

**4. Why can the browser display products without reaching PostgreSQL directly?**

Inventory Service performs the query on the shopper’s behalf. The browser receives product data through the gateway. It has no reason to know the database address or password.

**5. How would you prove the VPC design works?**

First verify the VPC ID, address range and DNS settings. Once the app is deployed, check that an authorized product request returns the expected test data, a missing token returns 401, and the database has no public path. A successful API call alone cannot prove the database is private.
