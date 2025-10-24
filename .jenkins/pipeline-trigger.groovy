pipeline {
    agent {label 'worker'}
    stages {
        stage('Trigger edc-dataplane pipeline') {
            steps {
                script {
                    build job: 'DS4H/Microservices/edc-dataplane', parameters: [
                    ]
                }
            }
        }
    }
}