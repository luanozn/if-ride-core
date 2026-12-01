import { Construct } from 'constructs';
import {
    AmazonLinuxCpuType,
    GatewayVpcEndpointAwsService,
    InstanceClass,
    InstanceSize,
    InstanceType,
    IVpc,
    MachineImage,
    NatProvider,
    NatTrafficDirection,
    Peer,
    Port,
    SubnetType, UserData,
    Vpc,
} from "aws-cdk-lib/aws-ec2";
import { Stack } from "aws-cdk-lib";
import { ConfigProps } from "./utils/config-props";

export class VpcStack extends Stack {
    vpc: IVpc;

    constructor(scope: Construct, id: string, props: ConfigProps) {
        super(scope, id, props);

        const natUserData = UserData.forLinux();
        natUserData.addCommands('echo "Bootstrap NAT t4g.micro"');

        const natProvider = NatProvider.instanceV2({
            instanceType: InstanceType.of(InstanceClass.T4G, InstanceSize.MICRO),
            machineImage: MachineImage.latestAmazonLinux2023({
                cpuType: AmazonLinuxCpuType.ARM_64,
            }),
            defaultAllowedTraffic: NatTrafficDirection.OUTBOUND_ONLY,
            userData: natUserData,
        });

        this.vpc = new Vpc(this, 'IfRideVpc', {
            maxAzs: 2,
            natGatewayProvider: natProvider,
            natGateways: 1,
            subnetConfiguration: [
                {
                    name: 'Public',
                    subnetType: SubnetType.PUBLIC,
                    cidrMask: 24,
                },
                {
                    name: 'PrivateWithEgress',
                    subnetType: SubnetType.PRIVATE_WITH_EGRESS,
                    cidrMask: 24,
                },
                {
                    name: 'Private',
                    subnetType: SubnetType.PRIVATE_ISOLATED,
                    cidrMask: 24,
                },
            ],
        });

        natProvider.connections.allowFrom(
            Peer.ipv4(this.vpc.vpcCidrBlock),
            Port.allTraffic(),
            'Permitir trafego de saida das subnets privadas pela NAT Instance'
        );

        this.vpc.addGatewayEndpoint('S3Endpoint', {
            service: GatewayVpcEndpointAwsService.S3,
        });
    }
}