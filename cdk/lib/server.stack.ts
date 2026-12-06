import * as ec2 from 'aws-cdk-lib/aws-ec2';
import {CfnOutput, RemovalPolicy, Stack} from 'aws-cdk-lib';
import {Construct} from 'constructs';
import {
    IInstance,
    Instance,
    InstanceType, ISecurityGroup,
    MachineImage,
    SecurityGroup,
    SubnetType,
} from "aws-cdk-lib/aws-ec2";
import {ConfigProps} from "./utils/config-props";
import {Effect, ManagedPolicy, PolicyStatement, Role, ServicePrincipal} from "aws-cdk-lib/aws-iam";
import {SSM_PREFIX} from "./utils/constants";
import {EmailIdentity, Identity} from "aws-cdk-lib/aws-ses";
import {Repository} from "aws-cdk-lib/aws-ecr";
import {LogGroup, RetentionDays} from "aws-cdk-lib/aws-logs";
import {ParameterUtils} from "./utils/parameter-utils";

export class ServerStack extends Stack {
    instance: IInstance;
    securityGroup: ISecurityGroup;

    constructor(scope: Construct, id: string, props: ConfigProps) {
        super(scope, id, props);

        const vpc = props.resources!.vpc!;

        const securityGroup = new SecurityGroup(this, 'InstanceSG', {
            vpc,
            description: 'Permitir acesso apenas do CloudFront VPC Origin',
            allowAllOutbound: true,
        });

        securityGroup.addIngressRule(
            ec2.Peer.ipv4(vpc.vpcCidrBlock),
            ec2.Port.tcp(8080),
            'Permitir porta 8080 do CIDR da VPC (contingencia para CloudFront VPC Origin)'
        );

        const ec2Role = new Role(this, 'IFRideEc2Role', {
            assumedBy: new ServicePrincipal('ec2.amazonaws.com'),
            description: 'Role para a instância EC2 acessar SSM Parameter Store e SES',
        });

        ec2Role.addManagedPolicy(ManagedPolicy.fromAwsManagedPolicyName('AmazonSSMManagedInstanceCore'))

        ec2Role.addToPolicy(new PolicyStatement({
            effect: Effect.ALLOW,
            actions: ['ssm:GetParametersByPath', 'ssm:GetParameter'],
            resources: [`arn:aws:ssm:${this.region}:${this.account}:parameter${SSM_PREFIX}/*`],
        }));

        ec2Role.addToPolicy(new PolicyStatement({
            effect: Effect.ALLOW,
            actions: ['kms:Decrypt'],
            resources: [`arn:aws:kms:${this.region}:${this.account}:key/*`],
            conditions: {
                StringEquals: {
                    'kms:ViaService': [
                        `ssm.${this.region}.amazonaws.com`,
                        `secretsmanager.${this.region}.amazonaws.com`,
                    ],
                },
            },
        }));

        ec2Role.addToPolicy(new PolicyStatement({
            effect: Effect.ALLOW,
            actions: ['secretsmanager:GetSecretValue'],
            resources: [
                `arn:aws:secretsmanager:${this.region}:${this.account}:secret:${SSM_PREFIX}/*`,
            ],
        }));

        ec2Role.addToPolicy(new PolicyStatement({
            effect: Effect.ALLOW,
            actions: [
                'logs:CreateLogStream',
                'logs:PutLogEvents',
                'logs:DescribeLogStreams',
            ],
            resources: [`arn:aws:logs:${this.region}:${this.account}:log-group:/aws/ec2/if-ride-core:*`],
        }));

        const emailIdentity = new EmailIdentity(this, 'IFGoianoIdentity', {
            identity: Identity.email(props.ses.email),
        });

        ec2Role.addToPolicy(new PolicyStatement({
            effect: Effect.ALLOW,
            actions: ['ses:SendEmail', 'ses:SendRawEmail'],
            resources: [
                `arn:aws:ses:${this.region}:${this.account}:identity/${emailIdentity.emailIdentityName}`
            ],
            conditions: {
                'StringEquals': {
                    'ses:FromAddress': props.ses.email
                }
            }
        }));

        const ecrRepo = new Repository(this, 'IfRideCoreRepo', {
            repositoryName: 'if-ride-core',
            removalPolicy: RemovalPolicy.DESTROY,
            emptyOnDelete: true,
            lifecycleRules: [
                {
                    maxImageCount: 3,
                    description: 'Limpeza de imagens antigas para economia de custo',
                },
            ],
        });

        const instance = new Instance(this, 'IfRideServer', {
            vpc,
            instanceType: InstanceType.of(ec2.InstanceClass.T3, ec2.InstanceSize.MICRO),
            machineImage: MachineImage.latestAmazonLinux2023(),
            securityGroup: securityGroup,
            role: ec2Role,
            vpcSubnets: { subnetType: SubnetType.PRIVATE_WITH_EGRESS },
            httpTokens: ec2.HttpTokens.REQUIRED,
            httpPutResponseHopLimit: 2,
        });

        ecrRepo!.grantPull(instance)

        instance.addUserData(
            'dnf install -y docker',
            'systemctl enable --now docker',
            'usermod -aG docker ec2-user'
        );


        const appLogGroup = new LogGroup(this, 'IfRideAppLogs', {
            logGroupName: '/aws/ec2/if-ride-core',
            retention: RetentionDays.ONE_WEEK,
            removalPolicy: RemovalPolicy.DESTROY,
        });

        appLogGroup.grantWrite(ec2Role);

        this.instance = instance;
        this.securityGroup = securityGroup;

        ParameterUtils.createParameter(
            this,
            'InstanceIdParam',
            instance.instanceId,
            'server/instance-id'
        );
    }
}